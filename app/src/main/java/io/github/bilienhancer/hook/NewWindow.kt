package io.github.bilienhancer.hook

import android.content.Context
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.NewPage
import io.github.bilienhancer.core.StandInId
import io.github.bilienhancer.core.VideoPage
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * The player of the new page's small window, in the app or over the home screen, which outlives the page. One session plays
 * video after video. R8 renames its members, so they are found by their types.
 */
internal class NewWindow(session: Any, private val reader: NewPageReader) : VideoPlayer {
    private val session = WeakReference(session)
    private val shape = Shape(session.javaClass)

    /** Null once the window closed. */
    private val live: Any? get() = session.get()?.takeIf { reader.read { shape.isActive(it) } == true }

    override val isClosed: Boolean get() = live == null

    override val inWindow get() = true

    /** No page of its own to show anything on. */
    override val context: Context? get() = ReportSender.currentApplication()

    override val quality: Int get() = read(shape.controls::quality) ?: 0

    override fun page(): VideoPage? = read(shape::page)

    override fun position(): Int? = read { session -> shape.playing(session)?.let(shape::position) }

    override fun speed(): Float? = read(shape.controls::speed)

    /** 0 while unknown. */
    fun length(): Int = read { session -> shape.playing(session)?.let(shape::length) } ?: 0

    override fun seekTo(ms: Int): Boolean = read { session ->
        shape.seek.invoke(null, session, ms.toLong())
        true
    } ?: false

    private fun <T : Any> read(value: (Any) -> T?): T? = live?.let { session -> reader.read { value(session) } }

    private class Shape(type: Class<*>) {
        private val fields = type.instanceFields()
        val controls = PlayerControls(type)

        private val scope = fields.single { it.type.name == "kotlinx.coroutines.CoroutineScope" }
        private val active = type.classLoader!!.load("kotlinx.coroutines.CoroutineScopeKt").publicMethod("isActive", scope.type)

        /** Two methods answer the video being played, one of them only while the player has it loaded. */
        private val playables = type.declaredMethods.filter { !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType.positionOf() != null }
            .onEach { it.isAccessible = true }
        private val playable = playables.first().returnType
        private val readPosition = playable.positionOf()!!
        private val lengthOf = playable.methods.single { it.parameterCount == 0 && it.returnType.name == "kotlin.time.Duration" }
        private val lengthValue = lengthOf.returnType.instanceFields().single()

        private val flows = fields.filter { it.type.name == "kotlinx.coroutines.flow.MutableStateFlow" }
        private val valueOf = flows.first().type.publicMethod("getValue")

        /** Holds what plays, and what answers that video's [KEY]. */
        private var item: Pair<Field, Method>? = null

        /** `(session, milliseconds)` */
        val seek: Method = type.declaredMethods.single {
            Modifier.isStatic(it.modifiers) && it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(type, Long::class.java))
        }.apply { isAccessible = true }

        fun isActive(session: Any) = active.invoke(null, scope.get(session)) as Boolean

        fun playing(session: Any): Any? = playables.map { it.invoke(session) }.distinct().singleOrNull()

        fun position(playing: Any) = NewPage.millis(readPosition.invoke(playing) as Long)

        fun length(playing: Any) = lengthOf.invoke(playing)?.let { NewPage.millis(lengthValue.getLong(it)) }

        fun page(session: Any): VideoPage? {
            val (flow, key) = item ?: flows.firstNotNullOfOrNull { flow -> keyOf(session, flow)?.let { flow to it } }?.also { item = it } ?: return null
            val played = valueOf.invoke(flow.get(session)) ?: return null
            val (aid, cid) = KEY.matchEntire(key.invoke(played) as String)!!.groupValues.drop(1).map(String::toLong)
            return if (aid in Bvid.AIDS && !StandInId.isOne(aid) && cid > 0) VideoPage(aid, cid) else null
        }

        private fun keyOf(session: Any, flow: Field): Method? {
            val played = valueOf.invoke(flow.get(session)) ?: return null
            if (played.javaClass.declaredFields.none { it.type.simpleName == "VideoBizType" }) return null
            return played.javaClass.declaredMethods.single {
                !Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == String::class.java && KEY.matches(it.invoke(played) as String)
            }
        }
    }

    private companion object {
        /** `aid+cid` */
        val KEY = Regex("""(\d+)\+(\d+)""")
    }
}

/** The progress bar of that window, which Compose lays out from boxes. [draw] gets the scope to draw over them on. */
internal class NewWindowBar(loader: ClassLoader, draw: (scope: Any) -> Unit) {
    private val compose = HostCompose(loader)
    private val drawContent = loader.load("androidx.compose.ui.graphics.drawscope.ContentDrawScope").publicMethod("drawContent")
    private val drawWithContent =
        loader.load("androidx.compose.ui.draw.DrawModifierKt").publicMethod("drawWithContent", compose.modifierType, compose.function(1))

    /** The same one every time, or the bar would count as changed. */
    private val drawn = compose.lambda(1) { (scope) ->
        drawContent.callHost(scope)
        draw(scope!!)
    }

    /** The [modifier] of the bar, to give it instead. */
    fun over(modifier: Any): Any = drawWithContent.callHost(null, modifier, drawn)!!
}
