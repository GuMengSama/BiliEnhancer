package io.github.bilipure.hook

import io.github.bilipure.core.Category
import io.github.bilipure.core.Config
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features
import io.github.bilipure.core.RecordingLogger
import io.github.bilipure.core.Router
import io.github.bilipure.core.Rule
import io.github.bilipure.core.flags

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
            Feature(key, "t", "s", Category.AD, defaultOn = false, rules = rules.toList())
    }
}

/** Hides [hidden] class names from adapters; everything else comes from the test class path. */
class HidingLoader(private val hidden: Set<String>) : ClassLoader(testLoader) {
    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name in hidden) throw ClassNotFoundException(name)
        return super.loadClass(name, resolve)
    }
}

val testLoader: ClassLoader = checkNotNull(AdapterRig::class.java.classLoader)
