package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.util.SizeF
import io.github.bilienhancer.core.Bvid
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.NewPage
import io.github.bilienhancer.core.StandInId
import io.github.bilienhancer.core.VideoPage
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The new page's player behind its seek service, of which the page builds one for every video it plays. R8 renames the
 * members of both, so they are found by their types.
 */
internal class NewPlayer(service: Any, private val reader: NewPageReader) : VideoPlayer {
    private val service = WeakReference(service)
    private val shape = Shape(service.javaClass)

    /** Null once the page moved on to another video or closed. */
    private val live: Any? get() = service.get()?.takeIf { reader.read { shape.isActive(it) } == true }

    /** What this version built differently shows here, before anything plays. Only [seekTo] cannot be tried out. */
    init {
        context
        page()
        position()
        speed()
    }

    override val context: Context? get() = read(shape::context)

    val activity: Activity? get() = unwrapActivity(context)

    override val isClosed: Boolean get() = live == null

    override val perVideo get() = true

    override val quality: Int get() = read(shape.controls::quality) ?: 0

    override fun page(): VideoPage? = read(shape::page)

    override fun position(): Int? = read(shape::position)

    override fun speed(): Float? = read(shape.controls::speed)

    override fun seekTo(ms: Int): Boolean = read { service ->
        shape.seekTo(service, ms)
        true
    } ?: false

    private fun <T : Any> read(value: (Any) -> T?): T? = live?.let { service -> reader.read { value(service) } }

    private class Shape(type: Class<*>) {
        private val fields = type.instanceFields()

        private val vertex = PageVertex(type)

        /** What the page plays: its first two longs are the video's aid and cid. */
        private val media = fields.single { field -> field.type.instanceFields().any { it.type.simpleName == "BusinessType" } }
        private val ids = media.type.instanceFields().filter { it.type == LONG }.take(2)

        private val machine = fields.single { it.type.positionOf() != null }
        private val readPosition = machine.type.positionOf()!!

        val controls = PlayerControls(type)

        /** The other parameter says whether the controls show or hide afterwards, null for neither. */
        private val seek = type.declaredMethods.single {
            it.returnType == VOID && it.parameterCount == 2 && it.parameterTypes[0] == LONG && it.parameterTypes[1].simpleName == "SeekControlsExitPolicy"
        }.open()

        fun isActive(service: Any) = vertex.isActive(service)

        fun context(service: Any) = vertex.context(service)

        fun page(service: Any): VideoPage? {
            val (aid, cid) = media.get(service).let { played -> ids.map { it.getLong(played) } }
            return if (aid in Bvid.AIDS && !StandInId.isOne(aid) && cid > 0) VideoPage(aid, cid) else null
        }

        fun position(service: Any) = NewPage.millis(readPosition.invoke(machine.get(service)) as Long)

        fun seekTo(service: Any, ms: Int) {
            seek.invoke(service, NewPage.duration(ms), null)
        }
    }

    companion object {
        private val LONG = Long::class.javaPrimitiveType!!
        private val VOID = Void.TYPE

        private val service = FieldOf { type -> type.simpleName == "PlayerSeekService" }
        private val length = FieldOf { type -> type.name == "kotlin.time.Duration" }
        private val lengthValue = FieldOf { type -> type == LONG }

        /** The seek service that ran [step], a coroutine of its own. */
        fun serviceOf(step: Any): Any = service.get(step)!!

        /** The length of the video in the progress bar state [state], 0 while unknown. */
        fun duration(state: Any): Int = length.get(state)?.let { NewPage.millis(lengthValue.get(it) as Long) } ?: 0
    }
}

/** The controls that [owner], a player or what holds one, keeps in a field: the speed and the quality that play. */
internal class PlayerControls(owner: Class<*>) {
    private val controls = owner.instanceFields().single { it.type.speedField() != null }
    private val speedController = controls.type.speedField()!!
    private val speedOf = speedController.type.declaredMethods.single { it.returnType == Float::class.java && it.parameterCount == 0 }.open()

    /** Bilibili boxes the number of a quality in a class of its own, which sorts by it. */
    private val qualityOf = controls.type.declaredMethods.singleOrNull {
        it.parameterCount == 0 && Comparable::class.java.isAssignableFrom(it.returnType) && it.returnType.boxedInt() != null
    }?.open()
    private val qualityNumber = qualityOf?.returnType?.boxedInt()

    fun speed(owner: Any) = speedOf.invoke(speedController.get(controls.get(owner))) as Float

    /** 0 while the player has none yet. */
    fun quality(owner: Any): Int = qualityOf?.invoke(controls.get(owner))?.let { qualityNumber?.getInt(it) } ?: 0

    private fun Class<*>.boxedInt(): Field? =
        if (isPrimitive || isInterface) null else instanceFields().singleOrNull()?.takeIf { it.type == Int::class.javaPrimitiveType }

    private fun Class<*>.speedField(): Field? = instanceFields().firstOrNull { it.type.simpleName == "PlaySpeedControllerImpl" }
}

/** What answers where playback is, as the raw value of a `kotlin.time.Duration`. Null for a type that does not play. */
internal fun Class<*>.positionOf(): Method? =
    if (isInterface) methods.firstOrNull { it.name.startsWith("getCurrentPosition") && it.parameterCount == 0 && it.returnType == Long::class.java } else null

/**
 * Reads [what], the new page or a small window, until that fails once, because another Bilibili version built it
 * differently. Then only that part goes without: a feature that failed as a whole would stop on the old page too.
 */
internal class NewPageReader(private val log: Logger, private val what: String = "new page") {
    private val failed = AtomicBoolean(false)

    fun <T : Any> read(block: () -> T?): T? {
        if (failed.get()) return null
        return try {
            block()
        } catch (t: Throwable) {
            if (failed.compareAndSet(false, true)) log.warn("$what: built differently, so it goes without", t)
            null
        }
    }
}

/** Where a service of the new page belongs: the page's context, and a scope that ends with the service. */
internal class PageVertex(service: Class<*>) {
    private val loader = service.classLoader!!
    private val vertex = service.instanceFields().single { it.type.name == VERTEX }
    private val scopeOf = vertex.type.publicMethod("getCoroutineScope")
    private val localOf = vertex.type.methods.single { it.name == "getCompositionLocal" }
    private val active = loader.load("kotlinx.coroutines.CoroutineScopeKt").publicMethod("isActive", scopeOf.returnType)
    private val contextLocal = loader.load("${VERTEX}_androidKt").publicMethod("getLocalContextAware")
    private val contextOf = loader.load("androidx.activity.contextaware.ContextAware").publicMethod("peekAvailableContext")

    fun isActive(service: Any) = active.invoke(null, scopeOf.invoke(vertex.get(service))) as Boolean

    fun context(service: Any): Context? = contextOf.invoke(localOf.invoke(vertex.get(service), contextLocal.invoke(null))) as Context?

    private companion object {
        const val VERTEX = "kntr.common.trio.vertex.VertexContext"
    }
}

/** The only field of an object whose type is [wanted]. */
private class FieldOf(private val wanted: (Class<*>) -> Boolean) {
    private val found = ConcurrentHashMap<Class<*>, Field>()

    fun get(owner: Any): Any? =
        found.getOrPut(owner.javaClass) { owner.javaClass.instanceFields().single { wanted(it.type) } }.get(owner)
}

/** Android's canvas under a Compose draw scope. */
internal class ComposeCanvas(loader: ClassLoader) {
    private val scope = loader.load("androidx.compose.ui.graphics.drawscope.DrawScope")
    private val sizeOf = scope.publicMethod("getSize-NH-jbRc")
    private val context = scope.publicMethod("getDrawContext")
    private val canvas = context.returnType.publicMethod("getCanvas")
    private val native = loader.load("androidx.compose.ui.graphics.AndroidCanvas_androidKt").publicMethod("getNativeCanvas", canvas.returnType)

    /** Compose packs a size into a long, the width in its upper half. */
    fun size(scope: Any): SizeF {
        val packed = sizeOf.invoke(scope) as Long
        return SizeF(Float.fromBits((packed shr 32).toInt()), Float.fromBits(packed.toInt()))
    }

    fun of(scope: Any): Canvas = native.invoke(null, canvas.invoke(context.invoke(scope))) as Canvas
}

/** In name order, which is the order they are declared in where R8 named them. */
internal fun Class<*>.instanceFields(): List<Field> =
    declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
        .sortedWith(compareBy({ it.name.length }, { it.name }))
        .onEach { it.isAccessible = true }

private fun Method.open() = apply { isAccessible = true }
