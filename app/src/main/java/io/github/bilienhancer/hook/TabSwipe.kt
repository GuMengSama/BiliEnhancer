package io.github.bilienhancer.hook

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Follows one finger across the tabs. Taps and long presses stay with the view touched. */
internal class TabSwipe(
    context: Context,
    /** The finger's place in the tabs' parent. */
    private val onMove: (x: Float) -> Unit,
    /** The place it left at with its speed in px/s, or null when the swipe was cancelled. */
    private val onEnd: (x: Float?, speed: Float) -> Unit,
) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var tab: View? = null
    private var startX = 0f
    private var velocity: VelocityTracker? = null
    var active = false
        private set

    /** Whether the swipe took [event] from [view], which is at [left] in the tabs' parent. [release] ends the view's press. */
    fun onTouch(view: View, left: Int, event: MotionEvent, release: (MotionEvent) -> Unit): Boolean {
        val x = left + event.x
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (active) return true
            tab = view
            startX = x
            velocity?.recycle()
            velocity = VelocityTracker.obtain()
        }
        if (view !== tab) return active
        velocity?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!active && abs(x - startX) > slop) {
                    active = true
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    release(event)
                }
                if (active) onMove(x)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val taken = active
                val speed = velocity?.run { computeCurrentVelocity(1000); xVelocity } ?: 0f
                reset()
                if (taken) onEnd(x.takeIf { event.actionMasked == MotionEvent.ACTION_UP }, speed)
                return taken
            }
        }
        return active
    }

    fun reset() {
        active = false
        tab = null
        velocity?.recycle()
        velocity = null
    }
}

/**
 * The index in [centers], ordered left to right, that a swipe leaving at [x] picks: the nearest one, [button] included.
 * A [flick] of -1 or 1 that ends on [current] or on [button] carries on to the next tab that way.
 */
internal fun swipeTarget(centers: List<Float>, current: Int, button: Int, x: Float, flick: Int): Int {
    val nearest = centers.indices.minBy { abs(centers[it] - x) }
    if (flick == 0 || nearest != current && nearest != button) return nearest
    val next = nearest + flick
    return (if (next == button) next + flick else next).takeIf { it in centers.indices } ?: current
}
