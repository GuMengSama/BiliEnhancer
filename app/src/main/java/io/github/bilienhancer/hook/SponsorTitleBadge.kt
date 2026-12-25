package io.github.bilienhancer.hook

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ReplacementSpan
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.withTranslation
import androidx.core.view.allViews
import io.github.bilienhancer.core.SegmentCategory
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.ceil

/** The title can bind before or after the lookup, and the host replaces it on expand/collapse. */
internal class SponsorTitleBadge {
    private val titles = WeakHashMap<Activity, WeakReference<TextView>>()
    private val shown = WeakHashMap<Activity, Boolean>()

    fun bind(activity: Activity, view: TextView, text: CharSequence): CharSequence? {
        if (Looper.myLooper() != Looper.getMainLooper() || !isMainTitle(view)) return null
        titles[activity] = WeakReference(view)
        return decorate(view, text, shown[activity] == true)
    }

    // Recommendations and collection headers also use id/title. Only the main title has a sibling id/arrow.
    private fun isMainTitle(view: TextView): Boolean {
        val parent = view.parent as? ViewGroup ?: return false
        return (0 until parent.childCount).any {
            val sibling = parent.getChildAt(it)
            sibling is ImageView && nameOf(sibling) == "arrow"
        }
    }

    fun update(activity: Activity, enabled: Boolean) {
        if (enabled == (shown[activity] == true)) return
        if (enabled) shown[activity] = true else shown.remove(activity)
        val view = titles[activity]?.get() ?: boundUnseen(activity) ?: return
        val replacement = decorate(view, view.text, enabled) ?: return
        view.text = replacement
    }

    /** The title that got its text while nothing followed it. */
    private fun boundUnseen(activity: Activity): TextView? =
        activity.window.decorView.allViews.filterIsInstance<TextView>().firstOrNull { nameOf(it) == "title" && isMainTitle(it) }
            ?.also { titles[activity] = WeakReference(it) }

    private fun nameOf(view: View): String? =
        if (view.id > 0) runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull() else null

    private fun decorate(view: TextView, text: CharSequence, enabled: Boolean): CharSequence? {
        val badge = (text as? Spanned)?.getSpans(0, text.length, Badge::class.java)?.firstOrNull()
        if (!enabled) return badge?.original
        if (badge != null || text.isBlank()) return null
        val span = Badge(text, view.textSize)
        val result = SpannableStringBuilder(SponsorBadge.LABEL)
        result.setSpan(span, 0, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        // The collapsed host title is already truncated for the full row. Reserve space for the badge.
        val available = view.width - view.compoundPaddingLeft - view.compoundPaddingRight - span.width
        val title = if (available > 0 && text.trimEnd().endsWith("...")) {
            TextUtils.ellipsize(text, view.paint, available.toFloat(), TextUtils.TruncateAt.END)
        } else text
        return result.append(title)
    }

    private class Badge(val original: CharSequence, em: Float) : ReplacementSpan() {
        private val badge = SponsorBadge(em)
        val width = ceil(badge.width).toInt()

        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?) = width

        override fun draw(
            canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint,
        ) = badge.draw(canvas, x, y + (paint.ascent() + paint.descent()) / 2f)
    }
}

/** The 「赞助/恰饭」 badge for a title whose font size is [em] pixels. */
internal class SponsorBadge(val em: Float) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT
        textSize = em * 0.74f
    }
    val height = em * HEIGHT
    private val body = ink.measureText(LABEL) + em * 1.66f

    /** With the gap to the title. */
    val width = body + em * 0.28f
    private val shield = Path().apply {
        moveTo(0f, -0.42f)
        cubicTo(0.26f, -0.42f, 0.46f, -0.33f, 0.41f, -0.13f)
        quadTo(0.34f, 0.24f, 0f, 0.44f)
        quadTo(-0.34f, 0.24f, -0.41f, -0.13f)
        cubicTo(-0.46f, -0.33f, -0.26f, -0.42f, 0f, -0.42f)
        close()
    }
    private val play = Path().apply {
        moveTo(-0.1f, -0.23f)
        lineTo(0.2f, -0.05f)
        lineTo(-0.1f, 0.13f)
        close()
    }

    fun draw(canvas: Canvas, x: Float, center: Float) {
        val radius = height / 2f
        ink.color = SegmentCategory.SPONSOR.solidColor
        canvas.drawRoundRect(x, center - radius, x + body, center + radius, radius, radius, ink)
        ink.color = Color.WHITE
        canvas.drawText(LABEL, x + em * 1.28f, center - (ink.ascent() + ink.descent()) / 2f, ink)
        canvas.withTranslation(x + em * 0.68f, center) {
            scale(em, em)
            ink.color = 0xFFFB7299.toInt()
            drawPath(shield, ink)
            ink.color = Color.WHITE
            drawPath(play, ink)
        }
    }

    companion object {
        const val LABEL = "赞助/恰饭"

        /** In font sizes. */
        const val HEIGHT = 1.18f
    }
}
