package io.github.bilienhancer.core

import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * Bilibili has two live rooms, and both like on a double tap.
 *
 * The old one also pauses on a double tap on the player, which the server switches off: that is switched on again, and
 * the like is dropped. Its layouts that lie over the player only like, and there the like becomes the call the play
 * button makes. In the new room it always does.
 *
 * The located methods come from any thread, the rest is main thread only.
 */
internal class LiveDoubleTap(private val nanos: () -> Long = System::nanoTime) {
    private var toggledAt: Long? = null

    /** The old room's player view that was touched last. */
    private var playerView: WeakReference<Any>? = null
    private var inPlayerView = false
    private val left = Outcome.After { inPlayerView = false }

    /** The old room's method that likes by double tap. */
    @Volatile var oldLikeMethod: Method? = null

    /** The play and pause of the old room's player bridge, as the interface that both of Bilibili's bridges implement has it. */
    @Volatile private var bridgeToggle: Method? = null

    /** The play and pause of the new room's control service. */
    @Volatile var controlToggle: Method? = null

    /** Whether that service refuses to pause, which it does on a call with the streamer, and then it says so. */
    @Volatile var controlBlocked: Method? = null

    /** By gesture listener of a new room: the dispatcher of that room. */
    private val dispatchers = WeakHashMap<Any, WeakReference<Any>>()

    /** Takes the play and pause [located] in one of the bridges. */
    fun bridgeFound(located: Method) {
        bridgeToggle = located.declaringClass.interfaces.flatMap { it.methods.asList() }
            .single { it.name == located.name && it.parameterCount == 0 }
    }

    /** The old room's player [view] handles a touch, and likes from there when two touches end soon after each other. */
    fun touching(view: Any): Outcome {
        if (playerView?.get() !== view) playerView = WeakReference(view)
        inPlayerView = true
        return left
    }

    /** The old room's player view got a double tap and asks whether its pause is off. */
    fun nativePauseOff(): Outcome {
        val type = oldLikeMethod?.declaringClass
        val view = playerView?.get()
        if (type == null || view == null) return Outcome.Proceed
        val viewModel = view.held().firstOrNull(type::isInstance)
        return Outcome.Return(viewModel == null || !mayToggle(viewModel))
    }

    /** The old room's [viewModel] is about to like. */
    fun oldRoom(viewModel: Any): Outcome {
        if (inPlayerView) return Outcome.Return(null)
        val toggle = bridgeToggle ?: return Outcome.Proceed
        val fragment = viewModel.javaClass.methods.single { it.parameterCount == 0 && it.returnType.name == PLAYER_FRAGMENT }.call(viewModel)
        val bridges = fragment?.javaClass?.getMethod("getBridges")?.call(fragment) as Map<*, *>?
        val bridge = bridges?.values?.firstOrNull(toggle.declaringClass::isInstance) ?: return Outcome.Return(null)
        val locked = bridge.javaClass.getMethod("getLookScreen").call(bridge) == true
        if (!locked && mayToggle(viewModel)) toggle.call(bridge)
        return Outcome.Return(null)
    }

    /** Not when the view over the player already toggled for this very touch, nor on a call with the streamer. */
    private fun mayToggle(viewModel: Any): Boolean {
        val now = nanos()
        if (toggledAt?.let { now - it < SAME_TOUCH } == true || onCall(viewModel)) return false
        toggledAt = now
        return true
    }

    /** What the old room's play button checks: live data with a name of its own, made when first used. */
    private fun onCall(viewModel: Any): Boolean {
        val rendering = viewModel.held().filter { value -> value.javaClass.interfaces.any { it.name == "kotlin.Lazy" } }
            .filter { it.javaClass.getMethod("isInitialized").call(it) == true }
            .mapNotNull { it.javaClass.getMethod("getValue").call(it) }
            .firstOrNull { value -> generateSequence<Class<*>>(value.javaClass) { it.superclass }.any { CALL_STATE in value.held(it) } }
        return rendering != null && rendering.javaClass.getMethod("getValue").call(rendering) == true
    }

    /** The new room's [dispatcher] got [listener]. */
    fun listening(dispatcher: Any, listener: Any) {
        dispatchers[listener] = WeakReference(dispatcher)
    }

    /** The new room's [listener] is about to like. */
    fun newRoom(listener: Any): Outcome {
        val toggle = controlToggle ?: return Outcome.Proceed
        val blocked = controlBlocked ?: return Outcome.Proceed
        val control = dispatchers[listener]?.get()?.let { controlIn(it, toggle.declaringClass) } ?: return Outcome.Proceed
        if (blocked.call(control) == false) toggle.call(control)
        return Outcome.Return(true)
    }

    /** The control service held by another listener of [dispatcher], the one that shows the controls on a tap. */
    private fun controlIn(dispatcher: Any, type: Class<*>): Any? =
        dispatcher.held().filterIsInstance<List<*>>().flatten().filterNotNull()
            .flatMap { entry -> entry.held() }
            .flatMap { listener -> listener.held() }
            .firstOrNull(type::isInstance)

    private fun Any.held(type: Class<*> = javaClass): List<Any> =
        type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) || it.type.isPrimitive }
            .mapNotNull { it.apply { isAccessible = true }.get(this) }

    private fun Method.call(on: Any): Any? = apply { isAccessible = true }.invoke(on)

    companion object {
        const val PLAYER_FRAGMENT = "com.bilibili.bililive.support.container.LiveNormPlayerFragment"

        /** The name of the old room's live data that tells whether a call with the streamer is on screen. */
        const val CALL_STATE = "LiveRoomPlayerViewModel_isRTCRendering"

        /** Two views handle one touch within this time, in nanoseconds, and nobody double taps twice in it. */
        const val SAME_TOUCH = 100_000_000L

        val playerTouch = MethodRef(
            "com.bilibili.bililive.room.ui.roomv3.player.container.LiveRoomPlayerContainerView", "onTouch", listOf("android.view.MotionEvent"),
        )
        val nativePause = MethodRef("com.bilibili.bililive.tec.kvfactory.LiveKvUtils", "allowCancelLiveDoubleClickPause")
        val oldLike = MethodRef("com.bilibili.bililive.room.ui.roomv3.player.LiveRoomPlayerViewModel", "n1")
        val oldToggle = MethodRef("ah61", "m")
        val addListener = MethodRef("com.bilibili.live.room.gesture.dispatch.LiveRoomGestureDispatcher", "b", listOf("g4u0", "int"))
        val newLike = MethodRef("gk71", "c", listOf("j0g1"))
        val newToggle = MethodRef("com.bilibili.live.playercontrol.service.LivePlayerControlServiceImpl", "G")
        val newBlocked = MethodRef(newToggle.className, "zb")
    }
}

private val tap = LiveDoubleTap()

internal val liveDoubleTap = Feature(
    key = Features.LIVE_DOUBLE_TAP,
    title = "双击暂停 / 继续播放",
    summary = "替换双击点赞，重新进入直播间生效",
    category = Category.LIVE,
    defaultOn = false,
    rules = listOf(
        Rule.Method(LiveDoubleTap.playerTouch) { call -> tap.touching(call.receiver!!) },
        Rule.Method(LiveDoubleTap.nativePause) { tap.nativePauseOff() },
        Rule.Method(LiveDoubleTap.oldLike, found = { tap.oldLikeMethod = it }) { call -> tap.oldRoom(call.receiver!!) },
        Rule.Method(LiveDoubleTap.oldToggle, found = tap::bridgeFound) { Outcome.Proceed },
        Rule.Method(LiveDoubleTap.addListener) { call ->
            tap.listening(call.receiver!!, call.args[0]!!)
            Outcome.Proceed
        },
        Rule.Method(LiveDoubleTap.newLike) { call -> tap.newRoom(call.receiver!!) },
        Rule.Method(LiveDoubleTap.newToggle, found = { tap.controlToggle = it }) { Outcome.Proceed },
        Rule.Method(LiveDoubleTap.newBlocked, found = { tap.controlBlocked = it }) { Outcome.Proceed },
    ),
)
