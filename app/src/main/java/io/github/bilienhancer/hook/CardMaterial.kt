package io.github.bilienhancer.hook

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import kotlin.math.ceil

/**
 * The background of [box], which lies behind a card's text: the [cover] above it, mirrored and blurred. Where there is
 * nothing to show, the card's own background does.
 *
 * It draws [source], the cover's own render node, so a picture that loads later or a recycled card needs no new recording.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class CardMaterial(
    private val box: View,
    private val cover: View,
    private val source: RenderNode,
    private val theme: NightTheme,
    private val fail: (Throwable) -> Unit,
) : Drawable() {
    private val node = RenderNode("card material")
    private var night: Boolean? = null
    private var recorded = Sizes(0, 0, 0, 0)
    private var broken = false

    private data class Sizes(val width: Int, val height: Int, val coverWidth: Int, val coverHeight: Int)

    override fun draw(canvas: Canvas) {
        if (broken || !canvas.isHardwareAccelerated || box.top < cover.bottom || cover.width == 0 || cover.height == 0 || bounds.isEmpty) return
        val saved = canvas.save()
        try {
            drawCover(canvas)
        } catch (t: Throwable) {
            broken = true
            fail(t)
        } finally {
            canvas.restoreToCount(saved)
        }
    }

    private fun drawCover(canvas: Canvas) {
        val isNight = theme.isOn(box.context)
        if (isNight != night) {
            night = isNight
            node.setRenderEffect(effect(if (isNight) NIGHT else 1f))
        }
        val sizes = Sizes(bounds.width(), bounds.height(), cover.width, cover.height)
        if (sizes != recorded || !node.hasDisplayList()) record(sizes)
        canvas.clipRect(bounds)
        canvas.scale(DOWNSCALE, DOWNSCALE)
        canvas.drawRenderNode(node)
    }

    private fun record(sizes: Sizes) {
        recorded = sizes
        val width = ceil(sizes.width / DOWNSCALE)
        val height = ceil(sizes.height / DOWNSCALE)
        node.setPosition(0, 0, width.toInt(), height.toInt())
        val canvas = node.beginRecording()
        try {
            // Upside down, the color goes on where the cover ends.
            canvas.translate(0f, height)
            canvas.scale(width / sizes.coverWidth, -height / sizes.coverHeight)
            // The cover's node carries its own position in the card.
            canvas.translate(-cover.left.toFloat(), -cover.top.toFloat())
            canvas.drawRenderNode(source)
        } finally {
            node.endRecording()
        }
    }

    /** Takes the cover's hue but not its brightness, so that the host's text reads the same on each. */
    private fun effect(level: Float): RenderEffect {
        val radius = BLUR_DP * box.resources.displayMetrics.density / DOWNSCALE
        val rows = List(3) { row ->
            FloatArray(5) { column ->
                when (column) {
                    3 -> 0f
                    4 -> level * 255
                    else -> ((if (row == column) 1 else 0) - LUMA[column]) * COLOR
                }
            }
        }
        val matrix = ColorMatrix(rows[0] + rows[1] + rows[2] + floatArrayOf(0f, 0f, 0f, 1f, 0f))
        return RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix), RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val DOWNSCALE = 8f
        const val BLUR_DP = 24

        /** How much of the cover's color it takes, on white or, at night, on a gray of [NIGHT]. */
        const val COLOR = 0.45f
        const val NIGHT = 0.15f

        val LUMA = floatArrayOf(0.213f, 0.715f, 0.072f)
    }
}
