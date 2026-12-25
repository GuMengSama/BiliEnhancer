package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import java.util.Collections
import java.util.WeakHashMap

/** The badge in front of the new page's title. The title is a Compose text, so the badge is inline content of it. */
internal class NewPageTitle(private val reader: NewPageReader, private val isLabelled: (Activity) -> Boolean) {
    private var shape: Shape? = null

    /** The [args] to draw the title with instead, null to leave it. Runs only when the title is composed. */
    fun withBadge(loader: ClassLoader, args: List<Any?>): List<Any?>? = reader.read {
        val shape = shape ?: Shape(loader).also { shape = it }
        val inline = args[INLINE] as Map<*, *>
        shape.remember(args[COMPOSER]!!)
        if (BADGE in inline) return@read null
        val activity = unwrapActivity(shape.context(args[COMPOSER]!!))
        if (activity == null || !isLabelled(activity)) return@read null
        args.toMutableList().also {
            it[TEXT] = shape.prefixed(args[TEXT]!!)
            it[INLINE] = inline + (BADGE to shape.badge)
        }
    }

    /** Has the titles composed again, for what [isLabelled] says now. */
    fun refresh() {
        reader.read { shape?.composeAgain() }
    }

    private inner class Shape(loader: ClassLoader) {
        private val compose = HostCompose(loader)
        private val canvas = ComposeCanvas(loader)

        private val consume = compose.composerType.publicMethod("consume", loader.load("androidx.compose.runtime.CompositionLocal"))
        private val contextLocal = loader.load("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt").publicMethod("getLocalContext").invoke(null)

        /** What composes the titles. It outlives a composition without us, so a feature turned on again finds them. */
        private val callers: MutableSet<Any> = Collections.newSetFromMap(WeakHashMap())
        private val currentScope = compose.composerType.publicMethod("getRecomposeScope")
        private val keepScope = compose.composerType.publicMethod("recordUsed", currentScope.returnType)
        private val invalidate = currentScope.returnType.methods.single { it.parameterCount == 0 && it.returnType == Void.TYPE }

        private val text = loader.load("androidx.compose.ui.text.AnnotatedString")
        private val builder = loader.load("androidx.compose.ui.text.AnnotatedString\$Builder")
        private val newBuilder = builder.declaredConstructor(text)
        private val append = builder.publicMethod("append", text)
        private val built = builder.publicMethod("toAnnotatedString")
        private val label: Any = built.invoke(
            newBuilder.newInstance(text.declaredConstructor(String::class.java, List::class.java).newInstance("", emptyList<Any>())).also {
                loader.load("androidx.compose.foundation.text.InlineTextContentKt")
                    .publicMethod("appendInlineContent", builder, String::class.java, String::class.java).invoke(null, it, BADGE, SponsorBadge.LABEL)
            },
        )!!

        /** One for all titles: its size is in the title's own font size. */
        val badge: Any = inlineContent(loader)

        fun context(composer: Any) = consume.invoke(composer, contextLocal) as Context?

        fun remember(composer: Any) {
            val caller = currentScope.invoke(composer) ?: return
            keepScope.invoke(composer, caller)
            callers.add(caller)
        }

        fun composeAgain() = callers.forEach { invalidate.invoke(it) }

        fun prefixed(title: Any): Any = built.invoke(newBuilder.newInstance(label).also { append.invoke(it, title) })!!

        private fun inlineContent(loader: ClassLoader): Any {
            val model = SponsorBadge(MODEL_EM)
            val em = loader.load("androidx.compose.ui.unit.TextUnitKt").publicMethod("getEm", Float::class.java)
            val align = loader.load("androidx.compose.ui.text.PlaceholderVerticalAlign").getField("Companion").get(null)!!
            val center = align.javaClass.publicMethod("getTextCenter-J6kI3mc").invoke(align)
            val placeholder = loader.load("androidx.compose.ui.text.Placeholder")
            val size = placeholder.declaredConstructor(
                Long::class.java, Long::class.java, Int::class.java, loader.load("kotlin.jvm.internal.DefaultConstructorMarker"),
            ).newInstance(em.invoke(null, model.width / MODEL_EM), em.invoke(null, model.height / MODEL_EM), center, null)
            val drawn = loader.load("androidx.compose.ui.draw.DrawModifierKt")
                .publicMethod("drawBehind", compose.modifierType, compose.function(1))
                .invoke(null, compose.fill(widthOnly = false), compose.lambda(1) { draw(it[0]!!) })
            val spacer = loader.load("androidx.compose.foundation.layout.SpacerKt")
                .publicMethod("Spacer", compose.modifierType, compose.composerType, Int::class.java)
            return loader.load("androidx.compose.foundation.text.InlineTextContent").declaredConstructor(placeholder, compose.function(3))
                .newInstance(size, compose.lambda(3) { (_, composer, _) -> spacer.callHost(null, drawn, composer, 0) })
        }

        private var painter = SponsorBadge(MODEL_EM)

        private fun draw(scope: Any) {
            reader.read {
                val height = canvas.size(scope).height
                val em = height / SponsorBadge.HEIGHT
                if (painter.em != em) painter = SponsorBadge(em)
                painter.draw(canvas.of(scope), 0f, height / 2f)
            }
        }
    }

    private companion object {
        /** `(text, color, expanded, overflow, inline, onTextLayout, modifier, composer, changed)` */
        const val TEXT = 0
        const val INLINE = 4
        const val COMPOSER = 7

        const val BADGE = "bilienhancer-sponsor"
        const val MODEL_EM = 100f
    }
}
