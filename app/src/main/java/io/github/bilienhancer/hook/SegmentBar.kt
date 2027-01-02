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
import io.github.bilienhancer.core.Highlight
import io.github.bilienhancer.core.Segment
import io.github.bilienhancer.core.SegmentCategory

/** Which bar a [SegmentBar] colors, which says where its track is. */
enum class Track { SEEK_BAR, LINE }

/** Snapshot of segments, highlights, and total duration for one bar frame. */
internal data class BarSnapshot(
    val segments: List<Segment>,
    val highlights: List<Highlight>,
    val duration: Int,
) {
    val isEmpty: Boolean get() = (segments.isEmpty() && highlights.isEmpty()) || duration <= 0
}

/** Draws segments as bands and highlights as narrow markers, each in its category's color, over a track. */
internal class MarkPainter(density: Float) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val minHighlightPx = (3f * density).coerceAtLeast(3f)

    fun paint(canvas: Canvas, rect: RectF, shown: BarSnapshot) {
        val duration = shown.duration
        for (segment in shown.segments) {
            paint.color = segment.category.color
            canvas.drawRect(
                rect.left + rect.width() * segment.start / duration,
                rect.top,
                rect.left + rect.width() * minOf(segment.end, duration) / duration,
                rect.bottom,
                paint,
            )
        }
        paint.color = SegmentCategory.POI_HIGHLIGHT.color
        val half = minHighlightPx / 2f
        for (highlight in shown.highlights) {
            val cx = rect.left + rect.width() * minOf(highlight.timeMs, duration) / duration
            val left = (cx - half).coerceAtLeast(rect.left)
            val right = (cx + half).coerceAtMost(rect.right)
            if (right > left) canvas.drawRect(left, rect.top, right, rect.bottom, paint)
        }
    }
}

/** Draws a [BarSnapshot] over the track of [view], as an overlay that only the view keeps alive. */
internal class SegmentBar(
    val view: View,
    private val track: Track,
    private val live: () -> Boolean,
    private val fail: (Throwable) -> Unit,
    private val snapshot: () -> BarSnapshot,
) : Drawable(), View.OnLayoutChangeListener {
    private val rect = RectF()
    private val thumbRect = RectF()
    private val marks = MarkPainter(view.resources.displayMetrics.density)

    fun show() {
        view.overlay.add(this)
        view.addOnLayoutChangeListener(this)
        setBounds(0, 0, view.width, view.height)
    }

    fun hide() {
        view.overlay.remove(this)
        view.removeOnLayoutChangeListener(this)
    }

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, oldL: Int, oldT: Int, oldR: Int, oldB: Int) =
        setBounds(0, 0, v.width, v.height)

    override fun draw(canvas: Canvas) {
        try {
            if (!live()) return
            val shown = snapshot()
            if (shown.isEmpty || !measure()) return
            canvas.withSave {
                (view as? SeekBar)?.let(::clipOutThumb)?.let { clipOutRect(it) }
                marks.paint(this, rect, shown)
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
        thumbRect.set(bounds.left + dx, bounds.top + dy, bounds.right + dx, bounds.bottom + dy)
        return thumbRect
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
