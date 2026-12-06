package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.flags

fun AdapterRig.methodPoints(): List<MethodPoint> = router.methodTargets.map { MethodPoint(it, xposed, router, log) }

val AdapterRig.routeLog: List<String> get() = log.infos.filterNot { it.startsWith("point ") }

fun List<HookPoint>.scanAll(loader: ClassLoader = testLoader) {
    forEach { it.scan(loader) }
}

fun List<HookPoint>.statuses(): Map<String, PointStatus> = associate { it.id to it.status }

class AdapterRig(extra: List<Feature> = emptyList(), registry: List<Feature> = listOfNotNull(Features.byKey(Features.TRACE))) {
    val log = RecordingLogger()
    val xposed = FakeXposed()
    private val features = registry + extra
    val config = Config(features)
    val router = Router(features, config, log)

    private val overrides = mutableMapOf<String, Boolean>()

    fun enable(vararg keys: String) = set(keys, true)

    fun disable(vararg keys: String) = set(keys, false)

    private fun set(keys: Array<out String>, on: Boolean) {
        keys.forEach { overrides[it] = on }
        config.reload(flags(*overrides.toList().toTypedArray()))
    }

    companion object {
        fun feature(key: String, vararg rules: Rule) =
            Feature(key, "t", "s", Category.HOME, defaultOn = false, rules = rules.toList())
    }
}

/** Hides [hidden] class names from adapters; everything else comes from the test class path. */
class HidingLoader(private val hidden: Set<String>) : ClassLoader(testLoader) {
    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name in hidden) throw ClassNotFoundException(name)
        return super.loadClass(name, resolve)
    }
}

class MissesOnce(private val hidden: String) : ClassLoader(testLoader) {
    private var missed = false

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name == hidden && !missed) {
            missed = true
            throw ClassNotFoundException(name)
        }
        return super.loadClass(name, resolve)
    }
}

val testLoader: ClassLoader = checkNotNull(AdapterRig::class.java.classLoader)
