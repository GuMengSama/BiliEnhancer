package io.github.bilipure.hook

import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.Call
import io.github.bilipure.core.Logger
import io.github.bilipure.core.MethodRef
import io.github.bilipure.core.Outcome
import io.github.bilipure.core.Router
import io.github.libxposed.api.XposedInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * One hook per host method some feature has a [io.github.bilipure.core.Rule.Method] for, installed at startup whatever
 * the config says so toggles stay live. The router decides each call: it either runs or is answered with the rule's value.
 * Every target has its own install status, so one missing method fails only the features that need it.
 */
class MethodHooks(private val xposed: XposedInterface, private val router: Router, private val log: Logger) {
    private val statuses = ConcurrentHashMap<MethodRef, AdapterStatus>()
    private val callCount = AtomicLong()

    val calls: Long get() = callCount.get()

    /** Missing and Failed targets show up here before Installed ones. */
    val status: AdapterStatus
        get() {
            val all = router.methodTargets.map { status(it) }
            return all.firstOrNull { it is AdapterStatus.Failed }
                ?: all.firstOrNull { it is AdapterStatus.Missing }
                ?: AdapterStatus.Installed
        }

    fun status(target: MethodRef): AdapterStatus = statuses[target] ?: AdapterStatus.Missing("not installed")

    fun install(classLoader: ClassLoader) {
        for (target in router.methodTargets) {
            statuses[target] = try {
                attach(classLoader, target)
                AdapterStatus.Installed
            } catch (e: HookMissing) {
                AdapterStatus.Missing(e.what)
            } catch (t: Throwable) {
                log.error("method hook ${target.className}.${target.name} failed to install", t)
                AdapterStatus.Failed("${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }

    private fun attach(classLoader: ClassLoader, target: MethodRef) {
        val owner = classLoader.load(target.className)
        val method = owner.declaredMethod(target.name, *target.params.map { classLoader.loadType(it) }.toTypedArray())
        val returnType = method.returnType
        xposed.hook(method).intercept { chain ->
            callCount.incrementAndGet()
            when (val outcome = router.decide(target, Call(chain.args, returnType))) {
                is Outcome.Return -> outcome.value
                Outcome.Proceed -> chain.proceed()
            }
        }
    }
}
