package io.github.bilienhancer.hook

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.SeekBar
import androidx.core.graphics.withSave
import io.github.bilienhancer.core.Segment

/** Which bar a [SegmentBar] colors, which says where its track is. */
enum class Track { SEEK_BAR, LINE }

/**
 * Draws sponsor segments as green bands over the track of the view it is added to as an overlay. [snapshot] gives the
 * segments and the duration they are fractions of.
 *
 * A [Track.SEEK_BAR] track is the one the host seek bar draws: the horizontal span of its progress drawable inside the
 * paddings, which is also where the thumb travels, at the vertical position the progress drawable has right now (it
 * thickens while the user drags). The overlay draws over the thumb, so the thumb's rectangle is cut out. A
 * [Track.LINE] track is the whole view.
 */
internal class SegmentBar(
    private val view: View,
    private val track: Track,
    private val live: () -> Boolean,
    private val fail: (Throwable) -> Unit,
    private val snapshot: () -> Pair<List<Segment>, Int>,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR }
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        try {
            if (!live()) return
            val (segments, duration) = snapshot()
            if (segments.isEmpty() || duration <= 0 || !measure()) return
            canvas.withSave {
                (view as? SeekBar)?.let(::clipOutThumb)?.let { clipOutRect(it) }
                for (segment in segments) {
                    drawRect(
                        rect.left + rect.width() * segment.start / duration,
                        rect.top,
                        rect.left + rect.width() * minOf(segment.end, duration) / duration,
                        rect.bottom,
                        paint,
                    )
                }
            }
        } catch (t: Throwable) {
            fail(t)
        }
    }

    private fun measure(): Boolean {
        when (track) {
            Track.LINE -> rect.set(0f, 0f, view.width.toFloat(), view.height.toFloat())
            Track.SEEK_BAR -> {
                val bar = view as SeekBar
                val bounds = (bar.progressDrawable ?: return false).bounds
                rect.set(
                    (bar.paddingLeft + bounds.left).toFloat(),
                    (bar.paddingTop + bounds.top).toFloat(),
                    (bar.paddingLeft + bounds.right).toFloat(),
                    (bar.paddingTop + bounds.bottom).toFloat(),
                )
            }
        }
        return !rect.isEmpty
    }

    /** Where the seek bar draws its thumb: the thumb's bounds, shifted by the padding less the thumb offset. */
    private fun clipOutThumb(bar: SeekBar): RectF? {
        val bounds = bar.thumb?.bounds ?: return null
        val dx = (bar.paddingLeft - bar.thumbOffset).toFloat()
        val dy = bar.paddingTop.toFloat()
        return RectF(bounds.left + dx, bounds.top + dy, bounds.right + dx, bounds.bottom + dy)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val COLOR = 0xB300D400.toInt()
    }
}
