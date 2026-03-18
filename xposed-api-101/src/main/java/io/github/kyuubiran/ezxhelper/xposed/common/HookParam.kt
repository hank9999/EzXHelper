@file:Suppress("unused", "UNCHECKED_CAST", "NOTHING_TO_INLINE")

package io.github.kyuubiran.ezxhelper.xposed.common

import io.github.libxposed.api.XposedInterface.Chain

/**
 * Wraps [Chain] state before `proceed()` with ergonomic helpers around `this`, arguments.
 *
 * 包装 [Chain] 在 `proceed()` 之前的状态，便于处理 `this`、参数。
 *
 * @param chain the interceptor chain supplied by the runtime. | 运行时提供的拦截器链。
 */
class BeforeHookParam(
    private val chain: Chain,
) {

    private var skipped: Boolean = false

    internal val isSkipped: Boolean
        get() = skipped

    internal var _result: Any? = null
    internal var _throwable: Throwable? = null

    private var _args: Array<Any?>? = null
    internal var argsAccessed: Boolean = false
        private set

    /**
     * Gets the method / constructor being hooked.
     *
     * 获取被 hook 的方法 / 构造器
     */
    val member
        get() = chain.executable

    /**
     * Non-null receiver instance for instance methods.
     *
     * 实例方法对应的非空 this 对象。
     *
     * @throws NullPointerException if the hooked method is static. | 如果被 Hook 的方法是静态的。
     */
    val thisObject: Any
        get() = chain.thisObject
            ?: throw NullPointerException("static method should not have thisObject")

    /**
     * Receiver instance or `null` for static methods.
     *
     * 实例方法返回 this，静态方法返回 null。
     */
    val thisObjectOrNull: Any?
        get() = chain.thisObject

    /**
     * Convenience cast of [thisObject] to a specific type T.
     *
     * 将 [thisObject] 快捷转换为指定类型 T。
     *
     * @throws NullPointerException if the hooked method is static (via [thisObject]). | 如果被 Hook 的方法是静态的
     * @throws ClassCastException if the object is not of type T. | 如果对象不是 T 类型。
     */
    inline fun <T> thisObjectAs(): T = thisObject as T

    /**
     * Arguments passed to the hooked method or constructor.
     * Modifications to this array will change the arguments passed
     * to the original member.
     *
     * 被 Hook 的方法或构造器的参数数组。
     * 修改该数组会影响传入原始方法或构造器的实参。
     */
    val args: Array<Any?>
        get() {
            if (_args == null) {
                _args = chain.args.toTypedArray()
                argsAccessed = true
            }
            return _args!!
        }

    /**
     * Assign a return value and skip the original method or constructor.
     * For constructors the `result` is ignored.
     * Note: the after invocation callback will still be invoked.
     *
     * 设置返回值并跳过原始方法或构造器。
     * 对于构造器，`result` 会被忽略。
     * 注意：after 调用回调仍会执行。
     *
     * @param result The return value. | 返回值。
     */
    var result: Any?
        get() = _result
        set(value) {
            skipped = true
            _throwable = null
            _result = value
        }

    /**
     * Throws the given exception and skips the original method or constructor.
     * Note: the after invocation callback will still be invoked.
     *
     * 抛出指定异常并跳过原始方法或构造器。
     * 注意：after 调用回调仍会执行。
     *
     * @param throwable The exception to be thrown. | 要抛出的异常。
     */
    var throwable: Throwable?
        get() = _throwable
        set(value) {
            skipped = true
            _result = null
            _throwable = value
        }
}

/**
 * Wraps post-execution state to expose typed accessors.
 *
 * 包装方法执行后的状态，便捷读取或修改方法执行结果。
 *
 * @param executable the method / constructor being hooked. | 被 hook 的方法 / 构造器。
 * @param thisObj the `this` pointer or null for static. | this 指针，静态方法为 null。
 * @param args the arguments passed to the method. | 方法参数。
 * @param wasSkipped whether before callbacks skipped the original. | before 回调是否跳过了原始执行。
 * @param initialResult the result from proceed or before skip. | proceed 或 before skip 产生的结果。
 * @param initialThrowable the throwable from proceed or before skip. | proceed 或 before skip 产生的异常。
 */
class AfterHookParam(
    private val executable: java.lang.reflect.Executable,
    private val thisObj: Any?,
    private val args: Array<Any?>,
    private val wasSkipped: Boolean,
    initialResult: Any?,
    initialThrowable: Throwable?,
) {

    /**
     * Gets the method / constructor being hooked.
     *
     * 获取被 hook 的方法 / 构造器
     */
    val member
        get() = executable

    /**
     * Non-null receiver instance for instance methods.
     *
     * 实例方法对应的非空 this 对象。
     *
     * @throws NullPointerException if the hooked method is static. | 如果被 Hook 的方法是静态的。
     */
    val thisObject: Any
        get() = thisObj
            ?: throw NullPointerException("static method should not have thisObject")

    /**
     * Receiver instance or `null` for static methods.
     *
     * 实例方法返回 this，静态方法返回 null。
     */
    val thisObjectOrNull: Any?
        get() = thisObj

    /**
     * Convenience cast of [thisObject] to a specific type T.
     *
     * 将 [thisObject] 快捷转换为指定类型 T。
     *
     * @throws NullPointerException if the hooked method is static (via [thisObject]). | 如果被 Hook 的方法是静态的
     * @throws ClassCastException if the object is not of type T. | 如果对象不是 T 类型。
     */
    inline fun <T> thisObjectAs(): T = thisObject as T

    /**
     * Arguments passed to the hooked method or constructor.
     *
     * 被 Hook 的方法或构造器的参数数组。
     */
    fun getArgs(): Array<Any?> = args

    /**
     * Indicates whether before invocation skipped the original invocation.
     *
     * 指示 before 回调是否跳过原始方法执行。
     */
    val isSkipped: Boolean
        get() = wasSkipped

    /**
     * Read or replace the method result observed after execution.
     *
     * 获取或更新方法返回值。
     *
     * @param result The return value. | 返回值。
     */
    var result: Any? = initialResult

    /**
     * Read, replace, or clear the thrown exception; setting `null` suppresses it.
     *
     * 获取、替换或清除方法抛出的异常；设为 null 可阻止异常抛出。
     *
     * @param throwable The exception to be thrown. | 要抛出的异常。
     */
    var throwable: Throwable? = initialThrowable
}
