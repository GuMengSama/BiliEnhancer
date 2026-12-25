package io.github.bilienhancer.fakehost

import kntr.common.trio.vertex.VertexContext
import kotlin.time.Duration

/** The new page's seek service: R8 renamed its members and kept the names of these types. */
@Suppress("unused")
class PlayerSeekService(val a: VertexContext, val b: Playable, val c: Media, val d: Controls, private val e: (Long) -> Unit) {
    fun a(position: Long, policy: SeekControlsExitPolicy?) = e(position)

    interface Playable {
        fun getCurrentPosition(): Long
    }

    class Media(val a: Long, val b: Long, val c: BusinessType)

    class Controls(val a: PlaySpeedControllerImpl)

    class PlaySpeedControllerImpl {
        fun a() = 1.5f
    }

    class BusinessType

    class SeekControlsExitPolicy

    /** One step of the playback, and the progress bar state it answers. */
    class Step(val a: PlayerSeekService)

    class State(val a: Duration?)
}
