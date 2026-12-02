package io.github.bilipure.hook

import io.github.bilipure.core.Category
import io.github.bilipure.core.Config
import io.github.bilipure.core.Feature
import io.github.bilipure.core.Features
import io.github.bilipure.core.RecordingLogger
import io.github.bilipure.core.Router
import io.github.bilipure.core.Rule
import io.github.bilipure.core.flags

/** A router over the real registry plus one feature per rule kind. */
class AdapterRig(extra: List<Feature> = emptyList()) {
    val log = RecordingLogger()
    val xposed = FakeXposed()
    private val features = Features.all + extra
    val config = Config(features)
    val router = Router(features, config, log)

    fun enable(vararg keys: String) {
        config.reload(flags(*keys.map { it to true }.toTypedArray()))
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
