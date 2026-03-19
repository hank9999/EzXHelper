package io.github.kyuubiran.ezxhelper.xposed.common

import io.github.kyuubiran.ezxhelper.xposed.interfaces.IMethodAfterHookCallback
import io.github.kyuubiran.ezxhelper.xposed.interfaces.IMethodBeforeHookCallback
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.HookHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.lang.reflect.Executable
import java.lang.reflect.Proxy

class HookCallbackTest {
    private val executable = HookTarget::class.java.getDeclaredMethod("target", String::class.java)

    @Test
    fun higherPriorityAfterSeesArgsMutatedByLowerPriority() {
        val callback = newCallback()
        val afterSeenArgs = mutableListOf<String>()
        var originalArg: String? = null

        callback.register(
            priority = 100,
            before = IMethodBeforeHookCallback { param -> param.args[0] = "high" },
            after = IMethodAfterHookCallback { param ->
                afterSeenArgs += param.getArgs()[0] as String
            },
            onEmpty = {},
        )
        callback.register(
            priority = 50,
            before = IMethodBeforeHookCallback { param -> param.args[0] = "low" },
            after = IMethodAfterHookCallback { param ->
                afterSeenArgs += param.getArgs()[0] as String
            },
            onEmpty = {},
        )

        val result = invoke(callback, listOf(100, 50), arrayOf<Any?>("start")) { args ->
            originalArg = args[0] as String
            args[0]
        }

        assertEquals("low", originalArg)
        assertEquals("low", result)
        assertEquals(listOf("low", "low"), afterSeenArgs)
    }

    @Test
    fun higherPriorityAfterSeesSkipTriggeredByLowerPriority() {
        val callback = newCallback()
        val skippedStates = mutableListOf<Boolean>()
        var originalCalled = false

        callback.register(
            priority = 100,
            before = null,
            after = IMethodAfterHookCallback { param -> skippedStates += param.isSkipped },
            onEmpty = {},
        )
        callback.register(
            priority = 50,
            before = IMethodBeforeHookCallback { param -> param.result = "blocked" },
            after = IMethodAfterHookCallback { param -> skippedStates += param.isSkipped },
            onEmpty = {},
        )

        val result = invoke(callback, listOf(100, 50), arrayOf<Any?>("start")) {
            originalCalled = true
            "original"
        }

        assertFalse(originalCalled)
        assertEquals("blocked", result)
        assertEquals(listOf(true, true), skippedStates)
    }

    @Test
    fun recursiveInvocationKeepsStateSeparated() {
        val callback = newCallback()
        val afterSeenArgs = mutableListOf<String>()
        var nestedResult: Any? = null

        callback.register(
            priority = 100,
            before = IMethodBeforeHookCallback { param ->
                val arg = param.args[0] as String
                if (arg == "outer") {
                    nestedResult = invoke(callback, listOf(100, 50), arrayOf<Any?>("inner")) { args ->
                        args[0]
                    }
                }
            },
            after = IMethodAfterHookCallback { param ->
                afterSeenArgs += param.getArgs()[0] as String
            },
            onEmpty = {},
        )
        callback.register(
            priority = 50,
            before = IMethodBeforeHookCallback { param ->
                param.args[0] = "${param.args[0]}-low"
            },
            after = null,
            onEmpty = {},
        )

        val outerResult = invoke(callback, listOf(100, 50), arrayOf<Any?>("outer")) { args ->
            args[0]
        }

        assertEquals("inner-low", nestedResult)
        assertEquals("outer-low", outerResult)
        assertEquals(listOf("inner-low", "outer-low"), afterSeenArgs)
    }

    private fun newCallback(): HookCallback = HookCallback.forExecutable(executable) {
        object : HookHandle {
            override fun getExecutable(): Executable = executable

            override fun unhook() = Unit
        }
    }

    private fun invoke(
        callback: HookCallback,
        priorities: List<Int>,
        initialArgs: Array<Any?>,
        original: (Array<Any?>) -> Any?,
    ): Any? {
        fun call(index: Int, args: Array<Any?>): Any? {
            if (index >= priorities.size) {
                return original(args)
            }

            val chain = chain(
                executable = executable,
                args = args,
                proceed = { nextArgs -> call(index + 1, nextArgs) },
            )
            return callback.intercept(chain, priorities[index])
        }

        return call(0, initialArgs)
    }

    @Suppress("UNCHECKED_CAST")
    private fun chain(
        executable: Executable,
        args: Array<Any?>,
        proceed: (Array<Any?>) -> Any?,
    ): Chain {
        return Proxy.newProxyInstance(
            Chain::class.java.classLoader,
            arrayOf(Chain::class.java),
        ) { _, method, methodArgs ->
            when (method.name) {
                "getExecutable" -> executable
                "getThisObject" -> HookTarget()
                "getArgs" -> args.toList()
                "getArg" -> args[(methodArgs?.get(0) as Int)]
                "proceed" -> {
                    val nextArgs = if (method.parameterCount == 0) args else methodArgs?.get(0) as Array<Any?>
                    proceed(nextArgs)
                }
                "proceedWith" -> {
                    val nextArgs = if (method.parameterCount == 1) args else methodArgs?.get(1) as Array<Any?>
                    proceed(nextArgs)
                }
                "hashCode" -> System.identityHashCode(args)
                "equals" -> false
                "toString" -> "TestChain(${args.contentToString()})"
                else -> error("Unsupported Chain method: ${method.name}")
            }
        } as Chain
    }

    private class HookTarget {
        @Suppress("unused")
        fun target(value: String): String = value
    }
}
