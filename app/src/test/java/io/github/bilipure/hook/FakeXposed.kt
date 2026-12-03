package io.github.bilipure.hook

import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.ParcelFileDescriptor
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.CtorInvoker
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedInterface.Invoker
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** Records hookers and runs them the way the framework does: the chain's proceed calls the real method. */
class FakeXposed : XposedInterface {
    class Hooked(val target: Executable, val hooker: Hooker)

    val hooks = ArrayList<Hooked>()
    var refuseHooks = false

    /** Invokes [target] through its hooker; proceed runs the real method, or builds the object, on the fake host class. */
    fun call(target: Executable, receiver: Any?, vararg args: Any?): Any? {
        val hooked = hooks.single { it.target == target }
        return hooked.hooker.intercept(object : Chain {
            override fun getExecutable() = target
            override fun getThisObject() = receiver
            override fun getArgs(): List<Any?> = args.toList()
            override fun getArg(index: Int): Any? = args[index]
            override fun proceed(): Any? = run(receiver, args)
            override fun proceed(newArgs: Array<Any?>): Any? = run(receiver, newArgs)
            override fun proceedWith(thisObject: Any): Any? = run(thisObject, args)
            override fun proceedWith(thisObject: Any, newArgs: Array<Any?>): Any? = run(thisObject, newArgs)

            private fun run(self: Any?, values: Array<out Any?>): Any? = try {
                target.isAccessible = true
                if (target is Constructor<*>) target.newInstance(*values) else (target as Method).invoke(self, *values)
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        })
    }

    override fun hook(executable: Executable): HookBuilder = object : HookBuilder {
        override fun setPriority(priority: Int) = this
        override fun setExceptionMode(mode: ExceptionMode) = this
        override fun setId(id: String?) = this
        override fun intercept(hooker: Hooker): HookHandle {
            check(!refuseHooks) { "hook refused" }
            hooks.add(Hooked(executable, hooker))
            return object : HookHandle {
                override fun getExecutable() = executable
                override fun unhook() {}
                override fun getId(): String? = null
                override fun replaceHook(hooker: Hooker): HookHandle = this
            }
        }
    }

    override fun getFrameworkName() = "Fake"
    override fun getFrameworkVersion() = "0"
    override fun getFrameworkVersionCode() = 0L
    override fun getFrameworkProperties() = 0L
    override fun hookClassInitializer(clazz: Class<*>): HookBuilder = unsupported()
    override fun deoptimize(executable: Executable) = false
    override fun getInvoker(method: Method): Invoker<*, Method> = unsupported()
    override fun <T : Any> getInvoker(constructor: Constructor<T>): CtorInvoker<T> = unsupported()
    override fun log(priority: Int, tag: String?, msg: String) {}
    override fun log(priority: Int, tag: String?, msg: String, tr: Throwable?) {}
    override fun getModuleApplicationInfo(): ApplicationInfo = unsupported()
    override fun getRemotePreferences(group: String): SharedPreferences = unsupported()
    override fun listRemoteFiles(): Array<String> = unsupported()
    override fun openRemoteFile(name: String): ParcelFileDescriptor = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException()
}
