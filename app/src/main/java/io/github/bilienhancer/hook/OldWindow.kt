package io.github.bilienhancer.hook

import android.view.View
import android.widget.ProgressBar
import io.github.bilienhancer.core.VideoPage
import java.lang.reflect.Field

/**
 * The small window of the old page, in the app or over the home screen. Its player is a player container like the page's,
 * behind Bilibili's card player. Only the step that moves its progress bar every second leads there. R8 renamed the fields
 * on the way, so they are found by their types.
 */
internal class OldWindow(loader: ClassLoader, step: Class<*>) {
    private val context = loader.load("tv.danmaku.video.bilicardplayer.ICardPlayerContext")
    private val containerType = loader.load("tv.danmaku.biliplayerv2.IPlayerContainer")

    private val bar = step.field { ProgressBar::class.java.isAssignableFrom(it) }
    private val panel = bar.type.field { type -> type.declaredFields.any { context.isAssignableFrom(it.type) } }
    private val token = panel.type.field(context::isAssignableFrom)
    private val player = token.type.field(context::isAssignableFrom)
    private var container: Field? = null

    fun bar(step: Any) = bar.get(step) as View

    /** Null while the window has no player. */
    fun container(step: Any): Any? {
        val player = panel.get(bar.get(step))?.let(token::get)?.let(player::get) ?: return null
        val field = container ?: player.javaClass.field { it == containerType }.also { container = it }
        return field.get(player)
    }

    private fun Class<*>.field(wanted: (Class<*>) -> Boolean) =
        declaredFields.single { wanted(it.type) }.apply { isAccessible = true }
}

/** [player] in a small window. What fails there ends the window's part and not the feature. */
internal class WindowPlayer(private val player: VideoPlayer, private val reader: NewPageReader) : VideoPlayer by player {
    override val inWindow get() = true

    override fun page(): VideoPage? = reader.read(player::page)

    override fun position(): Int? = reader.read(player::position)

    override fun speed(): Float? = reader.read(player::speed)

    override fun seekTo(ms: Int): Boolean = reader.read { player.seekTo(ms) } ?: false
}
