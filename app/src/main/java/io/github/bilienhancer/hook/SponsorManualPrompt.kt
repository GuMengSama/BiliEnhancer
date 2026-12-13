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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * Floating capsule prompt shown near the bottom of the video activity for manual-skip segments and POI highlights.
 * Holds only weak references to the shown View so it never retains a finished Activity.
 */
internal class SponsorManualPrompt {
    private val main = Handler(Looper.getMainLooper())
    private var shownView: WeakReference<View>? = null
    private var dismissRunnable: Runnable? = null

    fun show(
        activity: Activity,
        title: String,
        subtitle: String,
        actionLabel: String,
        accentColor: Int,
        onAction: () -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        dismiss()
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
            ?: activity.window?.decorView as? ViewGroup
            ?: return
        root.findViewWithTag<View>(PROMPT_TAG)?.let(::removeFromParent)

        fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density + 0.5f).toInt()

        val prompt = LinearLayout(activity).apply {
            tag = PROMPT_TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            elevation = dp(12).toFloat()
            setPadding(dp(14), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(BACKGROUND_COLOR)
            }
            setOnClickListener {
                dismiss()
                onAction()
            }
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
            setPadding(dp(12), 0, dp(12), 0)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(ACTION_BACKGROUND_COLOR)
            }
            setOnClickListener {
                dismiss()
                onAction()
            }
        }

        val closeButton = TextView(activity).apply {
            text = "×"
            textSize = 16f
            gravity = Gravity.CENTER
            minWidth = dp(28)
            minHeight = dp(32)
            setTextColor(SECONDARY_TEXT_COLOR)
            setOnClickListener { dismiss() }
        }

        prompt.addView(dot, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
        prompt.addView(
            textColumn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(12)
            },
        )
        prompt.addView(actionButton)
        prompt.addView(
            closeButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4)
            },
        )

        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        ).apply {
            bottomMargin = dp(88)
            marginStart = dp(16)
            marginEnd = dp(16)
        }

        root.addView(prompt, params)
        val weakPrompt = WeakReference<View>(prompt)
        shownView = weakPrompt
        val hide = Runnable {
            weakPrompt.get()?.let(::removeFromParent)
            if (shownView === weakPrompt) shownView = null
            dismissRunnable = null
        }
        dismissRunnable = hide
        main.postDelayed(hide, DURATION_MS)
    }

    fun dismiss() {
        dismissRunnable?.let(main::removeCallbacks)
        dismissRunnable = null
        shownView?.get()?.let(::removeFromParent)
        shownView = null
    }

    private fun removeFromParent(view: View) {
        (view.parent as? ViewGroup)?.removeView(view)
    }

    private companion object {
        const val PROMPT_TAG = "bilienhancer_sponsor_manual_prompt"
        const val BACKGROUND_COLOR = 0xE0222226.toInt()
        const val SECONDARY_TEXT_COLOR = 0xCCFFFFFF.toInt()
        const val ACTION_BACKGROUND_COLOR = 0xFFFB7299.toInt()
        const val DURATION_MS = 8_000L
    }
}
