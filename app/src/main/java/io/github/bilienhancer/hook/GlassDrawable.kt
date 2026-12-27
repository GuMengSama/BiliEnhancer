package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.RequiresApi
import kotlin.math.ceil

/** What [view] draws, which HWUI keeps up to date. */
@SuppressLint("BlockedPrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi")
internal fun renderNodeOf(view: View): RenderNode? = runCatching {
    View::class.java.getDeclaredField("mRenderNode").apply { isAccessible = true }.get(view) as? RenderNode
}.getOrNull()

internal fun isLowRam(context: Context) = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true

/**
 * Frosted glass for the background of [bar]: what [content], a sibling of [bar], shows behind it, blurred, tinted and cut to a capsule.
 *
 * It draws [content]'s own render node, so HWUI follows scrolling without a new recording: only a move of [bar] needs one.
 */
internal class GlassDrawable(private val content: View, private val bar: View) : Drawable() {
    private val density = bar.resources.displayMetrics.density
    private val pad = ceil(BLUR_RADIUS_DP * density / DOWNSCALE) * DOWNSCALE
    private val contentNode = if (isLowRam(bar.context)) null else renderNodeOf(content)
    private val blurNode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && contentNode != null) newBlurNode(density) else null

    private val shape = Path()
    private var tint = 0
    private var solid = 0
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        // The clip leaves the inner half.
        strokeWidth = density
    }

    private var barX = 0f
    private var barY = 0f
    private var stale = true
    private var broken = false

    /** Drawn into the glass, a [SurfaceView] would take the glass's scale for its own place on screen. */
    private var surface: SurfaceView? = null
    private var observer: ViewTreeObserver? = null
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { findSurface() }

    /** Recycling a card detaches its surface without a layout. */
    private val onSurfaceGone = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            content.post(::findSurface)
        }
    }
    private val onContent = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = watch()
        override fun onViewDetachedFromWindow(v: View) = unwatch()
    }

    var color: Int = Color.WHITE
        set(value) {
            if (field == value) return
            field = value
            applyColor()
            stale = true
            invalidateSelf()
        }

    init {
        applyColor()
        if (blurNode != null) {
            content.addOnAttachStateChangeListener(onContent)
            if (content.isAttachedToWindow) watch()
        }
    }

    /** Called for every frame of [bar]'s window. */
    fun onPreDraw() {
        if (!blurs() || !moved()) return
        // A software draw records nothing, so noting the place there would leave this asking for frames for ever.
        barX = bar.x
        barY = bar.y
        stale = true
        invalidateSelf()
    }

    fun release() {
        content.removeOnAttachStateChangeListener(onContent)
        unwatch()
    }

    private fun blurs() = observer != null && surface == null && !broken

    private fun moved() = barX != bar.x || barY != bar.y

    private fun watch() {
        if (observer != null) return
        observer = content.viewTreeObserver.also { it.addOnGlobalLayoutListener(onLayout) }
        findSurface()
        refresh()
    }

    private fun unwatch() {
        observer?.let { if (it.isAlive) it.removeOnGlobalLayoutListener(onLayout) }
        observer = null
        setSurface(null)
        refresh()
    }

    private fun findSurface() {
        if (observer == null) return
        val found = surfaceIn(content)
        if (found === surface) return
        setSurface(found)
        refresh()
    }

    private fun setSurface(found: SurfaceView?) {
        surface?.removeOnAttachStateChangeListener(onSurfaceGone)
        surface = found
        found?.addOnAttachStateChangeListener(onSurfaceGone)
    }

    private fun refresh() {
        stale = true
        if (!blurs()) blurNode?.discardDisplayList()
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        val radius = bounds.height() / 2f
        shape.rewind()
        shape.addRoundRect(RectF(bounds), radius, radius, Path.Direction.CW)
        stale = true
    }

    override fun draw(canvas: Canvas) {
        if (shape.isEmpty) return
        val saved = canvas.save()
        canvas.clipPath(shape)
        canvas.drawColor(if (canvas.isHardwareAccelerated && blurs() && drawBlur(canvas)) tint else solid)
        canvas.drawPath(shape, rim)
        canvas.restoreToCount(saved)
    }

    /** False, for good, when this device cannot: an error here would otherwise end Bilibili's draw. */
    private fun drawBlur(canvas: Canvas): Boolean {
        val blur = blurNode ?: return false
        val source = contentNode ?: return false
        val saved = canvas.save()
        return try {
            if (stale || !blur.hasDisplayList()) record(blur, source)
            canvas.translate(-pad, -pad)
            canvas.scale(DOWNSCALE, DOWNSCALE)
            canvas.drawRenderNode(blur)
            true
        } catch (_: Exception) {
            broken = true
            false
        } finally {
            canvas.restoreToCount(saved)
        }
    }

    private fun record(blur: RenderNode, source: RenderNode) {
        barX = bar.x
        barY = bar.y
        val width = ceil((bounds.width() + 2 * pad) / DOWNSCALE).toInt()
        val height = ceil((bounds.height() + 2 * pad) / DOWNSCALE).toInt()
        blur.setPosition(0, 0, width, height)
        val canvas = blur.beginRecording(width, height)
        try {
            // Transparent pixels would bleed in as a dark edge.
            canvas.drawColor(color)
            canvas.scale(1 / DOWNSCALE, 1 / DOWNSCALE)
            // The content's node carries its own position in the parent.
            canvas.translate(pad - barX, pad - barY)
            canvas.drawRenderNode(source)
        } finally {
            blur.endRecording()
        }
        stale = false
    }

    private fun applyColor() {
        val rgb = color and 0xFFFFFF
        val light = Color.luminance(color) > 0.5f
        tint = rgb or (if (light) LIGHT_TINT_ALPHA else DARK_TINT_ALPHA)
        solid = rgb or SOLID_ALPHA
        rim.color = if (light) LIGHT_RIM else DARK_RIM
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val DOWNSCALE = 4f
        const val BLUR_RADIUS_DP = 24f
        const val LIGHT_TINT_ALPHA = 0xB3 shl 24
        const val DARK_TINT_ALPHA = 0xA6 shl 24
        const val SOLID_ALPHA = 0xEB shl 24
        const val LIGHT_RIM = 0x16000000
        const val DARK_RIM = 0x26FFFFFF

        @RequiresApi(Build.VERSION_CODES.S)
        fun newBlurNode(density: Float) = RenderNode("glass").apply {
            // HWUI's sigma is 0.57735 * radius + 0.5, and the constant does not shrink with the image.
            val radius = (BLUR_RADIUS_DP * density / DOWNSCALE - 0.65f).coerceAtLeast(1f)
            setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
        }

        /** An invisible parent can turn visible without a layout, so only a gone one hides its surface. */
        fun surfaceIn(view: View): SurfaceView? {
            if (view.visibility == View.GONE) return null
            if (view is SurfaceView) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) surfaceIn(view.getChildAt(i))?.let { return it }
            return null
        }
    }
}
