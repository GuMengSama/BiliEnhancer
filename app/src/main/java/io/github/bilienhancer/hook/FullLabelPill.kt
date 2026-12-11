package io.github.bilienhancer.hook

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import io.github.bilienhancer.core.FullLabel
import java.lang.ref.WeakReference

/**
 * Shows a [FullLabel] as a pill before the video title on the detail page's intro tab, as a start compound drawable of
 * the title TextView, which survives the host rebinding its text. The window is found from an [anchor] view of the
 * player, which lives in the same activity. A layout listener puts the pill back when the host recreates the title view,
 * and does nothing while the pill sits on the current one. The title is only looked up while the intro list is at its
 * top, where its first row is the header, so a scrolled list never gives the pill to another row's title.
 */
internal class FullLabelPill(private val live: () -> Boolean, private val fail: (Throwable) -> Unit) {
    private var wanted: FullLabel? = null
    private var anchor = WeakReference<View>(null)
    private var ids: IntArray? = null
    private var title = WeakReference<TextView>(null)
    private var pill: PillDrawable? = null
    private var before: Drawable? = null
    private var beforePadding = 0

    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener {
        try {
            sync()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    /** Wants [label] shown, or no pill when null, in the window of [view]. */
    fun want(view: View, label: FullLabel?) {
        wanted = label
        if (label == null) {
            remove()
            unobserve()
            return
        }
        if (anchor.get() !== view) {
            unobserve()
            anchor = WeakReference(view)
            view.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
        }
        sync()
    }

    private fun unobserve() {
        anchor.get()?.viewTreeObserver?.removeOnGlobalLayoutListener(onLayout)
        anchor = WeakReference(null)
    }

    private fun sync() {
        val label = wanted
        if (label == null || !live()) {
            remove()
            return
        }
        val shown = pill
        val current = title.get()
        if (shown != null && shown.label == label && current != null && current.isAttachedToWindow && current.compoundDrawablesRelative[0] === shown) return
        remove()
        val found = anchor.get()?.rootView?.let(::findTitle) ?: return
        before = found.compoundDrawablesRelative[0]
        beforePadding = found.compoundDrawablePadding
        val drawable = PillDrawable(label, found.textSize)
        drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
        val (_, top, end, bottom) = found.compoundDrawablesRelative
        found.setCompoundDrawablesRelative(drawable, top, end, bottom)
        found.compoundDrawablePadding = (found.textSize * PAD_EM).toInt()
        pill = drawable
        title = WeakReference(found)
    }

    /** Takes the pill off the title it is on, giving back what was there. */
    private fun remove() {
        val shown = pill ?: return
        pill = null
        val on = title.get() ?: return
        title = WeakReference(null)
        val (start, top, end, bottom) = on.compoundDrawablesRelative
        if (start !== shown) return
        on.setCompoundDrawablesRelative(before, top, end, bottom)
        on.compoundDrawablePadding = beforePadding
        before = null
    }

    private fun findTitle(root: View): TextView? {
        val (containerId, recyclerId, titleId) = ids ?: resolveIds(root).also { ids = it }
        if (containerId == 0 || recyclerId == 0 || titleId == 0) return null
        val recycler = root.findViewById<View>(containerId)?.findViewById<ViewGroup>(recyclerId) ?: return null
        if (recycler.canScrollVertically(-1)) return null
        for (i in 0 until recycler.childCount) {
            (recycler.getChildAt(i).findViewById<View>(titleId) as? TextView)?.let { return it }
        }
        return null
    }

    private fun resolveIds(root: View): IntArray =
        listOf("fl_intro_container", "recycler", "title").map { root.resources.getIdentifier(it, "id", HOST) }.toIntArray()

    private companion object {
        const val HOST = "tv.danmaku.bili"
        const val PAD_EM = 0.3f
    }
}

/** A rounded rectangle in the label's color with "整个视频 · label" in black or white, whichever reads better, as high as the title's text. */
private class PillDrawable(val label: FullLabel, titleSize: Float) : Drawable() {
    private val text = "整个视频 · ${label.label}"
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = label.color or (0xFF shl 24) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = titleSize * TEXT_EM
        typeface = Typeface.DEFAULT_BOLD
        color = if (Color.luminance(background.color) > HALF_LUMINANCE) Color.BLACK else Color.WHITE
    }
    private val padding = ink.textSize * 0.5f
    private val width = (ink.measureText(text) + 2 * padding).toInt()
    private val height = (titleSize * HEIGHT_EM).toInt()
    private val rect = RectF()

    override fun getIntrinsicWidth() = width

    override fun getIntrinsicHeight() = height

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        val radius = rect.height() * 0.22f
        canvas.drawRoundRect(rect, radius, radius, background)
        val baseline = rect.centerY() - (ink.ascent() + ink.descent()) / 2
        canvas.drawText(text, rect.left + padding, baseline, ink)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val TEXT_EM = 0.72f
        const val HEIGHT_EM = 0.95f
        const val HALF_LUMINANCE = 0.179f
    }
}
