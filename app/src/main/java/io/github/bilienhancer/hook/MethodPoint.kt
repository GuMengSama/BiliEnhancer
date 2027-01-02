package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.Outcome
import io.github.bilienhancer.core.QualityRanges
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.SHUMENG_OTHER_NAMES
import io.github.bilienhancer.core.SHUMENG_SWITCH
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method

class MethodPoint(
    private val target: MethodRef,
    xposed: XposedInterface,
    private val router: Router,
    log: Logger,
) : HookPoint(target.id, xposed, log) {
    private lateinit var returnType: Class<*>
    private lateinit var params: List<Class<*>>
    private lateinit var loader: ClassLoader
    private lateinit var owner: Class<*>

    override fun find(classLoader: ClassLoader): Executable = when (target) {
        QualityRanges.initial -> classLoader.load(target.className).declaredMethods.singleOrNull {
            it.parameterCount == 1 && !it.parameterTypes[0].isPrimitive && it.returnType == Int::class.javaPrimitiveType
        } ?: throw HookMissing("unique initial quality method in ${target.className}")
        QualityRanges.legacy -> runCatching { classLoader.resolve(target) }.getOrElse {
            classLoader.resolve(target.copy(className = "z052"))
        }
        SHUMENG_SWITCH -> runCatching { classLoader.resolve(target) }.getOrElse { miss ->
            SHUMENG_OTHER_NAMES.firstNotNullOfOrNull { runCatching { classLoader.resolve(target.copy(className = it)) }.getOrNull() } ?: throw miss
        }
        else -> classLoader.resolve(target).also { found ->
            val held = target.holds
            if (held != null && found.declaringClass.declaredFields.none { it.type.name == held }) {
                throw HookMissing("class ${target.className} with a field of $held")
            }
        }
    }

    override fun bind(target: Executable, classLoader: ClassLoader) {
        returnType = when {
            this.target.isConstructor && target is Constructor<*> -> Void.TYPE
            !this.target.isConstructor && target is Method -> target.returnType
            else -> throw HookMissing("${target.show()} is not a ${if (this.target.isConstructor) "constructor" else "method"}")
        }
        params = target.parameterTypes.asList()
        loader = classLoader
        owner = target.declaringClass
        if (target is Method) router.found(this.target, target)
    }

    override fun intercept(chain: XposedInterface.Chain): Any? =
        when (val outcome = router.decide(target, Call(chain.args, returnType, params, loader, owner, chain.thisObject))) {
            is Outcome.Return -> outcome.value
            is Outcome.Rewrite -> chain.proceed(outcome.args.toTypedArray())
            is Outcome.After -> chain.proceed().also { outcome.action() }
            is Outcome.Transform -> outcome.result(chain.proceed())
            Outcome.Proceed, Outcome.Watched -> chain.proceed()
        }
}
