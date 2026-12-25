package io.github.bilienhancer.hook

import android.content.Context
import io.github.bilienhancer.core.VideoPage
import java.lang.ref.WeakReference

/** The player of one video page, of either of Bilibili's two generations. Answers null once the host let go of it. */
internal interface VideoPlayer {
    /** The context of its page, null when the player itself does not know. */
    val context: Context? get() = null
    val quality: Int get() = 0
    val audioStream: Int get() = 0

    /** Whether its page builds another one for the next video. */
    val perVideo: Boolean get() = false

    /** Whether it plays in a small window, whose buttons show on the page behind it. */
    val inWindow: Boolean get() = false

    /** Whether the host is done with it for good, where that shows. */
    val isClosed: Boolean get() = false

    /** The page it has loaded, null while it has none or the video has no BV id of its own. */
    fun page(): VideoPage?

    fun position(): Int?

    /** Null when the host does not expose it. */
    fun speed(): Float?

    /** False when there is no player left to seek. */
    fun seekTo(ms: Int): Boolean

    fun playUrl(audio: Boolean): String = ""
}

internal class OldPlayer(private val api: PlayerApi, container: Any) : VideoPlayer {
    private val core = WeakReference(api.core(container))
    private val director = WeakReference(api.director(container))

    override val quality get() = core.get()?.let(api::currentQuality) ?: 0
    override val audioStream get() = core.get()?.let(api::currentAudioStream) ?: 0

    override fun page() = director.get()?.let(api::page)

    override fun position() = core.get()?.let(api::position)

    override fun speed() = core.get()?.let(api::speed)

    override fun seekTo(ms: Int): Boolean {
        api.seekTo(core.get() ?: return false, ms)
        return true
    }

    override fun playUrl(audio: Boolean) = core.get()?.let { api.currentPlayUrl(it, audio) }.orEmpty()
}
