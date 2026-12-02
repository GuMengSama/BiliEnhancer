package io.github.bilipure.hook

import io.github.bilipure.core.Call
import io.github.bilipure.core.Logger
import io.github.bilipure.core.MethodRef
import io.github.bilipure.core.Outcome
import io.github.bilipure.core.Router
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable

/** Hooks one host method that some feature's [io.github.bilipure.core.Rule.Method] targets. The router decides each call. */
class MethodPoint(
    private val target: MethodRef,
    xposed: XposedInterface,
    private val router: Router,
    log: Logger,
) : HookPoint(target.id, xposed, log) {
    private lateinit var returnType: Class<*>

    override fun locate(classLoader: ClassLoader): Executable {
        val method = classLoader.resolve(target)
        returnType = method.returnType
        return method
    }

    override fun intercept(chain: XposedInterface.Chain): Any? =
        when (val outcome = router.decide(target, Call(chain.args, returnType))) {
            is Outcome.Return -> outcome.value
            Outcome.Proceed -> chain.proceed()
        }
}
