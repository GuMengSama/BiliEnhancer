package io.github.bilienhancer.hook

import android.animation.TimeAnimator
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.animation.PathInterpolator
import kotlin.math.abs
import kotlin.math.exp

/** The one highlight behind the bar's tabs, which slides to the tab selected last or follows a finger. */
internal class SelectionDrawable(private val inset: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val easing = PathInterpolator(0.3f, 0f, 0.1f, 1f)
    private var left = 0f
    private var right = 0f
    private var fromLeft = 0f
    private var fromRight = 0f
    private var toLeft = 0f
    private var toRight = 0f
    private var elapsed = 0L
    private var following = false
    private val clock = TimeAnimator().apply {
        setTimeListener { _, _, delta ->
            // Opening a page stalls the main thread: the slide then resumes where it was instead of skipping ahead.
            step(delta.coerceAtMost(MAX_STEP_MS))
            invalidateSelf()
        }
    }

    /** Grey all but disappears on dark glass. */
    fun showOn(glass: Int) {
        paint.color = if (Color.luminance(glass) > 0.5f) 0x33808080 else 0x22FFFFFF
        invalidateSelf()
    }

    fun moveTo(left: Float, right: Float, slide: Boolean) {
        if (left == toLeft && right == toRight) return
        fromLeft = this.left
        fromRight = this.right
        elapsed = 0
        following = false
        head(left, right, slide)
    }

    /** Trails the finger closely, so that a swipe started away from the highlight draws it in instead of making it jump. */
    fun follow(center: Float) {
        val half = (toRight - toLeft) / 2
        following = true
        head(center - half, center + half, slide = true)
    }

    private fun head(left: Float, right: Float, slide: Boolean) {
        toLeft = left
        toRight = right
        if (!slide || !ValueAnimator.areAnimatorsEnabled()) stop() else if (!clock.isStarted) clock.start()
        invalidateSelf()
    }

    private fun step(delta: Long) {
        if (following) {
            val share = 1 - exp(-delta / FOLLOW_MS)
            left += (toLeft - left) * share
            right += (toRight - right) * share
            if (abs(toLeft - left) < 0.5f && abs(toRight - right) < 0.5f) stop()
        } else {
            elapsed += delta
            val share = easing.getInterpolation((elapsed / DURATION_MS).coerceAtMost(1f))
            left = fromLeft + (toLeft - fromLeft) * share
            right = fromRight + (toRight - fromRight) * share
            if (elapsed >= DURATION_MS) stop()
        }
    }

    /** Ends at the target. */
    fun stop() {
        left = toLeft
        right = toRight
        clock.cancel()
    }

    override fun draw(canvas: Canvas) {
        val left = left + inset
        val right = right - inset
        if (right <= left) return
        val radius = bounds.height() / 2f - inset
        canvas.drawRoundRect(left, inset, right, bounds.height() - inset, radius, radius, paint)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val DURATION_MS = 320f
        const val FOLLOW_MS = 35f
        const val MAX_STEP_MS = 20L
    }
}
