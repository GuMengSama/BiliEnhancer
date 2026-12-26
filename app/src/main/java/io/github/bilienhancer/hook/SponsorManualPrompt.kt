package io.github.bilienhancer.hook

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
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
        if (activity.isFinishing || activity.isDestroyed) return false
        dismiss()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
            ?: activity.window?.decorView as? ViewGroup
            ?: return false

        fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density + 0.5f).toInt()

        val prompt = LinearLayout(activity)
        val shown = WeakReference<View>(prompt)
        fun onTap(action: () -> Unit) = View.OnClickListener {
            if (shownView === shown) {
                dismiss()
                action()
            }
        }

        prompt.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            elevation = dp(12).toFloat()
            setPadding(dp(Spacing.INSET), dp(Spacing.PART), dp(Spacing.INSET), dp(Spacing.PART))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(BACKGROUND_COLOR)
            }
            setOnClickListener(onTap(onAction))
        }

        val dot = View(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accentColor or 0xFF000000.toInt())
            }
        }

        val textColumn = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(activity).apply {
                    text = title
                    textSize = 13f
                    maxWidth = dp(180)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(Color.WHITE)
                },
            )
            addView(
                TextView(activity).apply {
                    text = subtitle
                    textSize = 11f
                    maxWidth = dp(180)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(SECONDARY_TEXT_COLOR)
                },
            )
        }

        val actionButton = TextView(activity).apply {
            text = actionLabel
            textSize = 13f
            gravity = Gravity.CENTER
            minWidth = dp(54)
            minHeight = dp(32)
            setPadding(dp(Spacing.PART), 0, dp(Spacing.PART), 0)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(ACTION_BACKGROUND_COLOR)
            }
            setOnClickListener(onTap(onAction))
        }

        val closeButton = TextView(activity).apply {
            text = "×"
            textSize = 16f
            gravity = Gravity.CENTER
            minWidth = dp(28)
            minHeight = dp(32)
            setTextColor(SECONDARY_TEXT_COLOR)
            setOnClickListener(onTap {})
        }

        prompt.addView(dot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(Spacing.TIGHT) })
        prompt.addView(
            textColumn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(Spacing.RELATED)
            },
        )
        prompt.addView(actionButton)
        prompt.addView(
            closeButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(Spacing.RELATED)
            },
        )

        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            (if (atTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL,
        ).apply {
            val lower = above?.shownView?.get()
            val margin = dp(CONTROLS_CLEARANCE_DP) + if (lower?.parent === root) maxOf(dp(LOWER_PROMPT_MIN_HEIGHT_DP), lower.height) + dp(Spacing.RELATED) else 0
            if (atTop) topMargin = margin else bottomMargin = margin
            marginStart = dp(Spacing.GUTTER)
            marginEnd = dp(Spacing.GUTTER)
        }

        root.addView(prompt, params)
        prompt.alpha = 0f
        prompt.translationY = dp(if (atTop) -Spacing.INSET else Spacing.INSET).toFloat()
        prompt.animate().alpha(1f).translationY(0f).setDuration(ENTER_MS).setInterpolator(DecelerateInterpolator())
        shownView = shown
        val hide = Runnable(::dismiss)
        dismissRunnable = hide
        main.postDelayed(hide, durationMs)
        return true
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
        const val BACKGROUND_COLOR = 0xE0222226.toInt()
        const val SECONDARY_TEXT_COLOR = 0xCCFFFFFF.toInt()
        const val ACTION_BACKGROUND_COLOR = 0xFFFB7299.toInt()
        const val DURATION_MS = 8_000L
        const val ENTER_MS = 200L
        const val EXIT_MS = 150L
    }
}
