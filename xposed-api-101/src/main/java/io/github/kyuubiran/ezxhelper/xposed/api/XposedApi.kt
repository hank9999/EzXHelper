@file:Suppress("unused")

package io.github.kyuubiran.ezxhelper.xposed.api

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.ParcelFileDescriptor
import io.github.kyuubiran.ezxhelper.xposed.EzXposed
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method

object XposedApi {
    private val base get() = EzXposed.base

    @JvmStatic
    fun getFrameworkName(): String = base.frameworkName

    @JvmStatic
    fun getFrameworkVersion(): String = base.frameworkVersion

    @JvmStatic
    fun getFrameworkVersionCode(): Long = base.frameworkVersionCode

    @JvmStatic
    fun getFrameworkProperties(): Long = base.frameworkProperties

    @JvmStatic
    fun hook(origin: Executable): XposedInterface.HookBuilder = base.hook(origin)

    @JvmStatic
    fun hookClassInitializer(origin: Class<*>): XposedInterface.HookBuilder = base.hookClassInitializer(origin)

    @JvmStatic
    fun deoptimize(executable: Executable): Boolean = base.deoptimize(executable)

    @JvmStatic
    fun getInvoker(method: Method): XposedInterface.Invoker<*, Method> = base.getInvoker(method)

    @JvmStatic
    fun <T> getInvoker(constructor: Constructor<T>): XposedInterface.CtorInvoker<T> = base.getInvoker(constructor)

    @JvmStatic
    fun log(priority: Int, tag: String?, msg: String) {
        base.log(priority, tag, msg)
    }

    @JvmStatic
    fun log(priority: Int, tag: String?, msg: String, throwable: Throwable?) {
        base.log(priority, tag, msg, throwable)
    }

    @JvmStatic
    fun getModuleApplicationInfo(): ApplicationInfo = base.moduleApplicationInfo

    @JvmStatic
    fun getRemotePreferences(group: String): SharedPreferences = base.getRemotePreferences(group)

    @JvmStatic
    fun listRemoteFiles(): Array<String> = base.listRemoteFiles()

    @JvmStatic
    fun openRemoteFile(name: String): ParcelFileDescriptor = base.openRemoteFile(name)
}
