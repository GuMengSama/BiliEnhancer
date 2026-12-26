package io.github.bilienhancer.hook

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.bilienhancer.core.Spacing
import java.lang.ref.WeakReference

/**
 * Floating capsule prompt shown near the bottom of the video activity for manual-skip segments and POI highlights.
 * Holds only weak references to the shown View so it never retains a finished Activity.
 * [shownView] is the prompt that takes taps. One on its way out has left it already, and swallows them.
 */
internal class SponsorManualPrompt {
    private val main = Handler(Looper.getMainLooper())
    private var shownView: WeakReference<View>? = null
    private var leavingView: WeakReference<View>? = null
    private var dismissRunnable: Runnable? = null

    val isShowing: Boolean get() = shownView?.get()?.parent != null

    fun show(
        activity: Activity,
        title: String,
        subtitle: String,
        actionLabel: String,
        accentColor: Int,
        durationMs: Long = DURATION_MS,
        above: SponsorManualPrompt? = null,
        atTop: Boolean = false,
        onAction: () -> Unit,
    ): Boolean {
        if (activity.isGone) return false
        dismiss()
        val screen = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
        val capsule = LinearLayout(activity)
        val shown = WeakReference<View>(capsule)
        fun leaving(action: () -> Unit) = View.OnClickListener {
            if (shownView === shown) {
                dismiss()
                action()
            }
        }
        capsule.fill(twoLines(title, subtitle), actionLabel, accentColor, act = leaving(onAction), close = leaving {})

        val below = above?.shownView?.get()?.takeIf { it.parent === screen }
        val taken = below?.let { maxOf(activity.px(LOWER_PROMPT_MIN_HEIGHT_DP), it.height) + activity.px(Spacing.RELATED) } ?: 0
        val offset = activity.px(CONTROLS_CLEARANCE_DP) + taken
        val gutter = activity.px(Spacing.GUTTER)
        val place = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or if (atTop) Gravity.TOP else Gravity.BOTTOM)
        if (atTop) place.setMargins(gutter, offset, gutter, 0) else place.setMargins(gutter, 0, gutter, offset)
        screen.addView(capsule, place)

        capsule.alpha = 0f
        capsule.translationY = activity.px(if (atTop) -Spacing.INSET else Spacing.INSET).toFloat()
        capsule.animate().alpha(1f).translationY(0f).setDuration(ENTER_MS).setInterpolator(DecelerateInterpolator())
        shownView = shown
        val hide = Runnable(::dismiss)
        dismissRunnable = hide
        main.postDelayed(hide, durationMs)
        return true
    }

    /** A dot in the color of the category, what it is about, the button, and a cross. The whole capsule works like the button. */
    private fun LinearLayout.fill(about: CharSequence, actionLabel: String, accentColor: Int, act: View.OnClickListener, close: View.OnClickListener) {
        gravity = Gravity.CENTER_VERTICAL
        background = pill(BACKGROUND_COLOR)
        elevation = context.px(Spacing.RELATED).toFloat()
        setPaddingRelative(context.px(Spacing.INSET), context.px(Spacing.RELATED), context.px(Spacing.TIGHT), context.px(Spacing.RELATED))
        setOnClickListener(act)

        val dot = View(context)
        dot.background = pill(accentColor or OPAQUE)
        addView(dot, LinearLayout.LayoutParams(context.px(DOT_DP), context.px(DOT_DP)))
        label(about).apply {
            maxLines = 2
            maxWidth = context.px(TEXT_MAX_WIDTH_DP)
            setPaddingRelative(context.px(Spacing.RELATED), 0, context.px(Spacing.PART), 0)
        }
        label(actionLabel).apply {
            background = pill(ACCENT_COLOR)
            setPadding(context.px(Spacing.INSET), context.px(Spacing.RELATED), context.px(Spacing.INSET), context.px(Spacing.RELATED))
            setOnClickListener(act)
        }
        label("×").apply {
            textSize = CROSS_SP
            setTextColor(FAINT_TEXT_COLOR)
            setPadding(context.px(Spacing.PART), context.px(Spacing.RELATED), context.px(Spacing.PART), context.px(Spacing.RELATED))
            setOnClickListener(close)
        }
    }

    private fun LinearLayout.label(text: CharSequence): TextView = TextView(context).also {
        it.text = text
        it.textSize = TEXT_SP
        it.setTextColor(Color.WHITE)
        addView(it)
    }

    private fun twoLines(title: String, detail: String): CharSequence = SpannableStringBuilder(title).apply {
        if (detail.isEmpty()) return@apply
        append("\n")
        val start = length
        append(detail)
        setSpan(RelativeSizeSpan(DETAIL_SCALE), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(FAINT_TEXT_COLOR), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Round at both ends, whatever its height. */
    private fun pill(color: Int) = GradientDrawable().apply {
        cornerRadius = Float.MAX_VALUE
        setColor(color)
    }

    /** Fades the prompt out. */
    fun dismiss() {
        val view = release() ?: return
        leavingView?.get()?.let(::removeFromParent)
        leavingView = WeakReference(view)
        view.animate().alpha(0f).setDuration(EXIT_MS).withEndAction { removeFromParent(view) }
    }

    /** Takes the prompt away at once, for when the video it is about is gone. */
    fun remove() {
        release()?.let(::removeFromParent)
        leavingView?.get()?.let(::removeFromParent)
    }

    private fun release(): View? {
        dismissRunnable?.let(main::removeCallbacks)
        dismissRunnable = null
        return shownView?.get().also { shownView = null }
    }

    private fun removeFromParent(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private companion object {
        /** Placement above the player's control bar, not a gap between two elements. */
        const val CONTROLS_CLEARANCE_DP = 88

        /** Height assumed for a prompt below that has not been laid out yet. */
        const val LOWER_PROMPT_MIN_HEIGHT_DP = 56
        const val DOT_DP = 8
        const val TEXT_MAX_WIDTH_DP = 180
        const val TEXT_SP = 13f
        const val CROSS_SP = 16f
        const val DETAIL_SCALE = 0.85f
        const val OPAQUE = 0xFF shl 24
        const val BACKGROUND_COLOR = 0xE0222226.toInt()
        const val FAINT_TEXT_COLOR = 0xCCFFFFFF.toInt()
        const val DURATION_MS = 8_000L
        const val ENTER_MS = 200L
        const val EXIT_MS = 150L
    }
}
