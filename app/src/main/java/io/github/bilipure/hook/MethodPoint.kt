package io.github.bilipure.hook

import io.github.bilipure.core.Call
import io.github.bilipure.core.Logger
import io.github.bilipure.core.MethodRef
import io.github.bilipure.core.Outcome
import io.github.bilipure.core.Router
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method

class MethodPoint(
    private val target: MethodRef,
    xposed: XposedInterface,
    private val router: Router,
    log: Logger,
) : HookPoint(target.id, xposed, log) {
    private lateinit var returnType: Class<*>

    override fun find(classLoader: ClassLoader): Executable = classLoader.resolve(target)

    override fun bind(target: Executable, classLoader: ClassLoader) {
        returnType = (target as? Method ?: throw HookMissing("${target.show()} is not a method")).returnType
    }

    override fun intercept(chain: XposedInterface.Chain): Any? =
        when (val outcome = router.decide(target, Call(chain.args, returnType))) {
            is Outcome.Return -> outcome.value
            Outcome.Proceed -> chain.proceed()
        }
}
