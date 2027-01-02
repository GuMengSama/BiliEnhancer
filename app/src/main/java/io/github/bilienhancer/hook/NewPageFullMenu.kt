package io.github.bilienhancer.hook

import android.app.Activity
import java.lang.ref.WeakReference

/**
 * The entries as a group of their own at the end of the 更多 panel in the new page's landscape full screen. Compose draws
 * that panel straight from code, so the group is drawn with Bilibili's own composables, found by their parameters.
 */
internal class NewPageFullMenu(private val reader: NewPageReader, private val entries: List<DescLinkEntry>) {
    private class Panel(activity: Activity, close: Any) {
        private val activity = WeakReference(activity)
        private val close = WeakReference(close)

        fun open(entry: DescLinkEntry, compose: HostCompose) {
            close.get()?.let { compose.run(it) }
            activity.get()?.let { if (entry.isEnabled()) entry.onClick(it) }
        }
    }

    private var panel: Panel? = null
    private var shape: Shape? = null

    fun opened(settings: Any, close: Any) {
        reader.read { panel = unwrapActivity(PageVertex(settings.javaClass).context(settings))?.let { Panel(it, close) } }
    }

    /** What the panel holds instead of [content], null to leave it. [layout] declares the panel's composables. */
    fun withEntries(layout: Class<*>, content: Any): Any? = reader.read {
        val shape = shape ?: Shape(layout).also { shape = it }
        val panel = panel ?: return@read null
        val shown = entries.filter { it.isEnabled() }
        if (shown.isEmpty() || shape.compose.isLambda(content)) return@read null
        shape.contentWith(content, shown.map { entry -> entry to shape.compose.lambda(0) { panel.open(entry, shape.compose) } })
    }

    private class Shape(layout: Class<*>) {
        val compose = HostCompose(layout.classLoader!!)
        private val wide = compose.fill(widthOnly = true)
        private val groupModifier = compose.loader.load("androidx.compose.foundation.layout.PaddingKt")
            .publicMethod("padding-qDBjuR0", compose.modifierType, FLOAT, FLOAT, FLOAT, FLOAT)
            .invoke(null, wide, SIDE_DP, 0f, SIDE_DP, BOTTOM_DP)

        /** `(modifier, rows, composer, changed)` */
        private val group = checkNotNull(layout.composable(compose.modifierType, compose.function(2), compose.composerType, INT))

        private val plainLink = layout.link()

        /**
         * `(title, icon, onClick, modifier, value, arrow, contentDescription, composer, changed, defaulted)`, until 9.23 with a
         * painter before the composer, which is drawn instead of the icon unless it is null, its default.
         */
        private val link = plainLink ?: checkNotNull(layout.link(compose.loader.load("androidx.compose.ui.graphics.painter.Painter")))

        /** Stand-ins for the parameters between modifier and composer, which [defaulted] leaves to their defaults. */
        private val optional = if (plainLink != null) arrayOf(null, false, null) else arrayOf(null, false, null, null)

        /** A bit for each parameter, from the first one on. */
        private val defaulted = ((1 shl optional.size) - 1) shl REQUIRED

        fun contentWith(content: Any, entries: List<Pair<DescLinkEntry, Any>>): Any {
            val rows = compose.lambda(2) { (composer, _) ->
                for ((entry, open) in entries) link.callHost(null, entry.label, entry.icon, open, wide, *optional, composer, 0, defaulted)
            }
            return compose.lambda(3) { (scope, composer, changed) ->
                compose.run(content, scope, composer, changed)
                group.callHost(null, groupModifier, rows, composer, 0)
            }
        }

        private fun Class<*>.link(vararg painter: Class<*>) = composable(
            TEXT, TEXT, compose.function(0), compose.modifierType, TEXT, Boolean::class.java, TEXT, *painter, compose.composerType, INT, INT,
        )

        private fun Class<*>.composable(vararg params: Class<*>) =
            declaredMethods.singleOrNull { it.parameterTypes.contentEquals(params) }?.apply { isAccessible = true }
    }

    private companion object {
        val TEXT = String::class.java
        val FLOAT = Float::class.java
        val INT = Int::class.java

        /** The margins of Bilibili's own groups. */
        const val SIDE_DP = 16f
        const val BOTTOM_DP = 20f

        /** title, icon, onClick and modifier */
        const val REQUIRED = 4
    }
}
