package io.github.bilienhancer.fakehost

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/** The session behind the new page's small window: R8 renamed its members and kept the names of some types. */
@Suppress("unused")
class FakeWindow(val a: CoroutineScope, val b: PlayerSeekService.Controls, item: Item, private val seek: (Long) -> Unit) {
    val c = MutableStateFlow<Any?>(listOf(item))
    val d = MutableStateFlow<Any?>(item)
    var at = 0
    var loaded = true

    private val playing = object : Playable {
        override fun getCurrentPosition() = at * 1_000_000L shl 1
        override fun u(): Duration? = 60_000.milliseconds
    }

    fun e(): Playable? = playing

    fun f(): Playable? = playing.takeIf { loaded }

    interface Playable {
        fun getCurrentPosition(): Long
        fun u(): Duration?
    }

    /** Other numbers come before the video's own, as the names of the fields fall. */
    class Item(private val cid: Long, private val aid: Long) {
        val a = 477_379_524L
        val b = 800L
        val c = VideoBizType.UGC

        fun a() = "a title"

        fun b() = "$aid+$cid"
    }

    enum class VideoBizType { UGC }

    companion object {
        @JvmStatic
        fun g(window: FakeWindow, ms: Long) = window.seek(ms)
    }
}
