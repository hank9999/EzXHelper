package io.github.kyuubiran.ezxhelper.xposed.common

import io.github.kyuubiran.ezxhelper.xposed.interfaces.IMethodAfterHookCallback
import io.github.kyuubiran.ezxhelper.xposed.interfaces.IMethodBeforeHookCallback
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Executable
import java.util.ArrayDeque
import java.util.TreeMap
import java.util.concurrent.CopyOnWriteArrayList

internal class HookCallback private constructor(
    private val hookerFactory: (priority: Int) -> HookHandle,
    private val target: Executable,
) {

    private data class Entry(
        val before: IMethodBeforeHookCallback?,
        val after: IMethodAfterHookCallback?,
    )

    private data class Bucket(
        val priority: Int,
        val entries: CopyOnWriteArrayList<Entry>,
        val hookHandle: HookHandle,
    )

    private data class BucketSnapshot(
        val priority: Int,
        val entries: Array<Entry>,
    )

    private class InvocationState(
        private val pendingBuckets: ArrayDeque<BucketSnapshot>,
        initialArgs: Array<Any?>,
    ) {
        var currentArgs: Array<Any?> = initialArgs
        var wasSkipped: Boolean = false
        var activeDepth: Int = 0

        fun consume(priority: Int): Array<Entry>? {
            val next = pendingBuckets.firstOrNull() ?: return null
            if (next.priority != priority) return null
            pendingBuckets.removeFirst()
            return next.entries
        }

        fun nextPriority(): Int? = pendingBuckets.firstOrNull()?.priority

        fun markSkipped() {
            wasSkipped = true
            pendingBuckets.clear()
        }
    }

    private val buckets = TreeMap<Int, Bucket>()
    private val lock = Any()
    private val invocationStates = ThreadLocal<ArrayDeque<InvocationState>>()

    fun register(
        priority: Int,
        before: IMethodBeforeHookCallback?,
        after: IMethodAfterHookCallback?,
        onEmpty: (priority: Int) -> Unit,
    ): HookHandle {
        require(before != null || after != null) { "No hook callback specified" }
        val entry = Entry(before, after)

        synchronized(lock) {
            buckets[priority]?.let { bucket ->
                bucket.entries.add(entry)
                return createHandle(entry, priority, onEmpty)
            }

            val newBucket = Bucket(
                priority = priority,
                entries = CopyOnWriteArrayList<Entry>().apply { add(entry) },
                hookHandle = hookerFactory(priority),
            )
            buckets[priority] = newBucket
        }

        return createHandle(entry, priority, onEmpty)
    }

    private fun createHandle(
        entry: Entry,
        priority: Int,
        onEmpty: (priority: Int) -> Unit,
    ): HookHandle = object : HookHandle {
        override fun getExecutable(): Executable = target

        override fun unhook() {
            val notifyPriority = synchronized(lock) {
                val current = buckets[priority] ?: return@synchronized null
                current.entries.remove(entry)
                if (current.entries.isEmpty()) {
                    buckets.remove(priority)
                    current.hookHandle.unhookQuietly()
                    priority
                } else {
                    null
                }
            }
            if (notifyPriority != null) {
                onEmpty(notifyPriority)
            }
        }
    }

    /**
     * Core interception method. Called from the framework's interceptor chain.
     * Bridges the single `intercept(Chain)` call into sequential before/after callbacks.
     *
     * 核心拦截方法。在框架拦截器链中被调用。
     * 将单次 `intercept(Chain)` 调用桥接为顺序的 before/after 回调。
     */
    fun intercept(chain: Chain, priority: Int): Any? {
        val state = obtainState(chain, priority) ?: return chain.proceed()
        val snapshot = state.consume(priority) ?: run {
            releaseStateIfDone(state)
            return chain.proceed()
        }

        if (snapshot.isEmpty()) {
            releaseStateIfDone(state)
            return chain.proceed()
        }

        state.activeDepth++
        try {
            // Phase 1: before callbacks
            val beforeParam = BeforeHookParam(chain)
            var executedIndex = -1

            for (i in snapshot.indices) {
                executedIndex = i
                val before = snapshot[i].before
                if (before != null) {
                    try {
                        before.onMethodHooked(beforeParam)
                    } catch (_: Throwable) {
                        // Ignore callback errors to keep the chain alive.
                    }
                }
                if (beforeParam.isSkipped) {
                    break
                }
            }

            if (beforeParam.argsAccessed) {
                state.currentArgs = beforeParam.args
            }

            // Phase 2: proceed or skip
            var result: Any?
            var throwable: Throwable?

            if (!beforeParam.isSkipped) {
                try {
                    result = if (beforeParam.argsAccessed) {
                        chain.proceed(beforeParam.args)
                    } else {
                        chain.proceed()
                    }
                    throwable = null
                } catch (t: Throwable) {
                    result = null
                    throwable = t
                }
            } else {
                state.markSkipped()
                result = beforeParam._result
                throwable = beforeParam._throwable
            }

            // Phase 3: after callbacks (reverse order)
            val afterParam = AfterHookParam(
                executable = chain.executable,
                thisObj = chain.thisObject,
                args = state.currentArgs,
                wasSkipped = state.wasSkipped,
                initialResult = result,
                initialThrowable = throwable,
            )

            for (index in executedIndex downTo 0) {
                val after = snapshot[index].after ?: continue
                val lastResult = afterParam.result
                val lastThrowable = afterParam.throwable
                try {
                    after.onMethodHooked(afterParam)
                } catch (_: Throwable) {
                    if (lastThrowable == null) {
                        afterParam.result = lastResult
                        afterParam.throwable = null
                    } else {
                        afterParam.throwable = lastThrowable
                    }
                }
            }

            // Phase 4: return final result
            val finalThrowable = afterParam.throwable
            if (finalThrowable != null) {
                throw finalThrowable
            }
            return afterParam.result
        } finally {
            state.activeDepth--
            releaseStateIfDone(state)
        }
    }

    fun isEmpty(): Boolean = synchronized(lock) { buckets.isEmpty() }

    private fun obtainState(chain: Chain, priority: Int): InvocationState? {
        val stack = invocationStates.get()
        val current = stack?.lastOrNull()
        if (current != null && current.nextPriority() == priority) {
            return current
        }

        val newState = createState(chain) ?: return null
        val targetStack = stack ?: ArrayDeque<InvocationState>().also { invocationStates.set(it) }
        targetStack.addLast(newState)
        return newState
    }

    private fun createState(chain: Chain): InvocationState? = synchronized(lock) {
        if (buckets.isEmpty()) return null
        val snapshots = ArrayDeque<BucketSnapshot>()
        for (bucket in buckets.descendingMap().values) {
            val entries = bucket.entries.toTypedArray()
            if (entries.isNotEmpty()) {
                snapshots.addLast(BucketSnapshot(bucket.priority, entries))
            }
        }
        if (snapshots.isEmpty()) return null
        InvocationState(snapshots, chain.args.toTypedArray())
    }

    private fun releaseState(state: InvocationState) {
        val stack = invocationStates.get() ?: return
        val iterator = stack.iterator()
        while (iterator.hasNext()) {
            if (iterator.next() === state) {
                iterator.remove()
                break
            }
        }
        if (stack.isEmpty()) {
            invocationStates.remove()
        }
    }

    private fun releaseStateIfDone(state: InvocationState) {
        if (state.activeDepth == 0) {
            releaseState(state)
        }
    }

    private fun HookHandle?.unhookQuietly() {
        this ?: return
        try {
            unhook()
        } catch (_: Throwable) {
            // Ignore errors while best-effort releasing the hook.
        }
    }

    companion object {
        fun forExecutable(
            executable: Executable,
            hookerFactory: (priority: Int) -> HookHandle,
        ): HookCallback {
            return HookCallback(hookerFactory, executable)
        }
    }
}
