package io.github.bilienhancer.core

import com.bilibili.bililive.support.container.LiveNormPlayerFragment
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class LiveDoubleTapTest {
    interface PlayerBridge {
        fun m()
    }

    class Bridge(private val locked: Boolean = false) : PlayerBridge {
        var playing = true
        @Suppress("unused") fun getLookScreen(): Boolean = locked
        override fun m() { playing = !playing }
    }

    /** The bridge the module locates, which is not the one in use. */
    class OtherBridge : PlayerBridge {
        override fun m() = Unit
    }

    open class LiveData(@Suppress("unused") private val name: String, private val value: Any?) {
        @Suppress("unused") fun getValue(): Any? = value
    }

    class MutableLiveData(name: String, value: Any?) : LiveData(name, value)

    class OldRoom(private val fragment: LiveNormPlayerFragment?, onCall: Boolean = false) {
        constructor(bridge: Bridge, onCall: Boolean = false) : this(LiveNormPlayerFragment(mapOf("other" to Any(), "player" to bridge)), onCall)

        @Suppress("unused") private val unused: Lazy<Any> = lazy { error("made too early") }
        @Suppress("unused") private val other = lazy { MutableLiveData("LiveRoomPlayerViewModel_other", true) }.also { it.value }
        @Suppress("unused") private val call = lazy { MutableLiveData(LiveDoubleTap.CALL_STATE, onCall) }.also { it.value }
        @Suppress("unused") fun fragment(): LiveNormPlayerFragment? = fragment
        fun like() = Unit
    }

    class PlayerView(@Suppress("unused") private val viewModel: OldRoom?)

    class Control(private val onCall: Boolean = false) {
        @JvmField var playing = true
        fun toggle() { playing = !playing }
        fun blocked(): Boolean = onCall
    }

    class LikeListener

    class ControlListener(@Suppress("unused") private val control: Control)

    class Entry(@Suppress("unused") private val listener: Any, @Suppress("unused") private val priority: Int)

    class Dispatcher(vararg listeners: Any) {
        @Suppress("unused") private val entries = listeners.map { Entry(it, 0) }
    }

    private var now = 0L
    private val tap = LiveDoubleTap { now }

    @Before
    fun locateAll() {
        tap.oldLikeMethod = OldRoom::class.java.getMethod("like")
        tap.bridgeFound(OtherBridge::class.java.getMethod("m"))
        tap.controlToggle = Control::class.java.getMethod("toggle")
        tap.controlBlocked = Control::class.java.getMethod("blocked")
    }

    /** [body] runs while [view] handles a touch. */
    private fun touch(view: PlayerView, body: () -> Unit = {}) {
        val outcome = tap.touching(view) as Outcome.After
        body()
        outcome.action()
    }

    @Test
    fun aLayoutOverThePlayerPausesThenResumesInsteadOfLiking() {
        val bridge = Bridge()
        val room = OldRoom(bridge)
        assertEquals(Outcome.Return(null), tap.oldRoom(room))
        assertEquals(false, bridge.playing)
        now += LiveDoubleTap.SAME_TOUCH
        assertEquals(Outcome.Return(null), tap.oldRoom(room))
        assertEquals(true, bridge.playing)
    }

    @Test
    fun thePlayerPausesByItselfAndOnlyDropsTheLike() {
        val bridge = Bridge()
        val room = OldRoom(bridge)
        val view = PlayerView(room)
        touch(view)
        assertEquals("its own pause is on", Outcome.Return(false), tap.nativePauseOff())
        touch(view) { assertEquals(Outcome.Return(null), tap.oldRoom(room)) }
        assertEquals("a quick swipe and tap only likes, so it does nothing", true, bridge.playing)
    }

    @Test
    fun oneTouchThatTwoViewsHandleTogglesOnce() {
        val bridge = Bridge()
        val room = OldRoom(bridge)
        touch(PlayerView(room))
        tap.oldRoom(room)
        assertEquals(false, bridge.playing)
        assertEquals("the player's own pause stays off", Outcome.Return(true), tap.nativePauseOff())
        now += LiveDoubleTap.SAME_TOUCH
        assertEquals(Outcome.Return(false), tap.nativePauseOff())
    }

    @Test
    fun anOldRoomOnACallKeepsPlaying() {
        val bridge = Bridge()
        val room = OldRoom(bridge, onCall = true)
        assertEquals(Outcome.Return(null), tap.oldRoom(room))
        assertEquals(true, bridge.playing)
        touch(PlayerView(room))
        assertEquals(Outcome.Return(true), tap.nativePauseOff())
    }

    @Test
    fun aLockedScreenKeepsPlaying() {
        val bridge = Bridge(locked = true)
        assertEquals(Outcome.Return(null), tap.oldRoom(OldRoom(bridge)))
        assertEquals(true, bridge.playing)
    }

    @Test
    fun anOldRoomWithoutAPlayerYetDoesNotLike() {
        assertEquals(Outcome.Return(null), tap.oldRoom(OldRoom(null)))
        touch(PlayerView(null))
        assertEquals(Outcome.Return(true), tap.nativePauseOff())
    }

    @Test
    fun aNewRoomTogglesItsOwnPlayer() {
        val (here, elsewhere) = Control() to Control()
        val (like, otherLike) = LikeListener() to LikeListener()
        val room = Dispatcher(like, ControlListener(here))
        val otherRoom = Dispatcher(otherLike, ControlListener(elsewhere))
        tap.listening(room, like)
        tap.listening(otherRoom, otherLike)
        assertEquals(Outcome.Return(true), tap.newRoom(like))
        assertEquals(false to true, here.playing to elsewhere.playing)
        tap.newRoom(like)
        assertEquals(true, here.playing)
    }

    @Test
    fun aNewRoomOnACallKeepsPlaying() {
        val control = Control(onCall = true)
        val like = LikeListener()
        val room = Dispatcher(like, ControlListener(control))
        tap.listening(room, like)
        assertEquals(Outcome.Return(true), tap.newRoom(like))
        assertEquals(true, control.playing)
    }

    @Test
    fun withoutTheHostsMethodsBilibiliDecides() {
        val tap = LiveDoubleTap { now }
        assertEquals(Outcome.Proceed, tap.nativePauseOff())
        assertEquals(Outcome.Proceed, tap.oldRoom(OldRoom(null)))
        assertEquals(Outcome.Proceed, tap.newRoom(LikeListener()))
        assertEquals("a listener of an unknown room", Outcome.Proceed, this.tap.newRoom(LikeListener()))
    }
}
