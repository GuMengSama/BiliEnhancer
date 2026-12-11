package io.github.bilienhancer.hook

import android.app.Activity
import android.content.ContextWrapper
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
 * Shows a [FullLabel] as a pill above the video title on the detail page's intro tab, as a top compound drawable of
 * the title TextView, which survives the host rebinding its text. The window is the decor view of the activity of a
 * player view. A layout listener puts the pill back when the host recreates the title view,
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
        val window = windowOf(view)
        if (anchor.get() !== window) {
            unobserve()
            anchor = WeakReference(window)
            window.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
        }
        sync()
    }

    /** The decor view of [view]'s activity, which is in the window even while [view] itself is detached. */
    private fun windowOf(view: View): View {
        var context = view.context
        while (context is ContextWrapper && context !is Activity) context = context.baseContext
        return (context as? Activity)?.window?.decorView ?: view.rootView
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
        if (shown != null && shown.label == label && current != null && current.isAttachedToWindow && current.compoundDrawablesRelative[1] === shown && shown.bounds.width() == lineWidth(current)) return
        remove()
        val found = anchor.get()?.let(::findTitle) ?: return
        if (lineWidth(found) <= 0) return
        before = found.compoundDrawablesRelative[1]
        beforePadding = found.compoundDrawablePadding
        val drawable = PillDrawable(label, found.textSize)
        drawable.setBounds(0, 0, lineWidth(found), drawable.intrinsicHeight)
        val (start, _, end, bottom) = found.compoundDrawablesRelative
        found.setCompoundDrawablesRelative(start, drawable, end, bottom)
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
        if (top !== shown) return
        on.setCompoundDrawablesRelative(start, before, end, bottom)
        on.compoundDrawablePadding = beforePadding
        before = null
    }

    /** The width the title's text lays out in, which the pill's line spans so the title keeps its own width. */
    private fun lineWidth(view: TextView): Int = view.width - view.compoundPaddingLeft - view.compoundPaddingRight

    private fun findTitle(root: View): TextView? {
        val (containerId, recyclerId, titleId) = ids ?: resolveIds(root).also { ids = it }
        if (containerId == 0 || recyclerId == 0 || titleId == 0) return null
        val recycler = withId(root, containerId).firstNotNullOfOrNull { container ->
            container.findViewById<ViewGroup>(recyclerId)?.takeIf { it.isShown }
        } ?: return null
        if (recycler.canScrollVertically(-1)) return null
        for (i in 0 until recycler.childCount) {
            (recycler.getChildAt(i).findViewById<View>(titleId) as? TextView)?.let { return it }
        }
        return null
    }

    /** Every view under [root] with [id], in tree order: the detail page has more than one pager. */
    private fun withId(root: View, id: Int): List<View> {
        val found = ArrayList<View>()
        fun visit(view: View) {
            if (view.id == id) found.add(view)
            if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
        }
        visit(root)
        return found
    }

    private fun resolveIds(root: View): IntArray =
        listOf("pager", "recycler", "title").map { root.resources.getIdentifier(it, "id", HOST) }.toIntArray()

    private companion object {
        const val HOST = "tv.danmaku.bili"
        const val PAD_EM = 0.3f
    }
}

/**
 * A line above the title with, at its start, a rounded rectangle in the label's color holding "整个视频 · label" in black
 * or white, whichever reads better. Its bounds span the title's width, so the title's text keeps all of it.
 */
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
        rect.set(bounds.left.toFloat(), bounds.top.toFloat(), (bounds.left + width).toFloat(), bounds.bottom.toFloat())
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
