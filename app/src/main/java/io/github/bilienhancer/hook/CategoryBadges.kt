package io.github.bilienhancer.hook

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import io.github.bilienhancer.core.Category
import kotlin.math.roundToInt

internal fun categoryBadge(context: Context, category: Category): Drawable {
    val kind = when (category) {
        Category.AD -> BadgeKind.AD
        Category.BLOAT -> BadgeKind.BLOAT
        Category.POPUP -> BadgeKind.POPUP
        Category.MISC -> BadgeKind.MISC
    }
    return createBadge(context, kind)
}

internal fun statusBadge(context: Context): Drawable = createBadge(context, BadgeKind.STATUS)

private enum class BadgeKind {
    AD,
    BLOAT,
    POPUP,
    MISC,
    STATUS,
}

private fun createBadge(context: Context, kind: BadgeKind): Drawable {
    val res = context.resources
    val density = res?.displayMetrics?.density?.takeIf { it > 0f } ?: 1f
    val dark = ((res?.configuration?.uiMode ?: 0) and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val accent = when (kind) {
        BadgeKind.AD -> if (dark) 0xFFFF75A0.toInt() else 0xFFE84A7F.toInt()
        BadgeKind.BLOAT -> if (dark) 0xFF8392FF.toInt() else 0xFF5B6CF0.toInt()
        BadgeKind.POPUP -> if (dark) 0xFFFFB24D.toInt() else 0xFFE68619.toInt()
        BadgeKind.MISC -> if (dark) 0xFF5CB3FF.toInt() else 0xFF1D8FE1.toInt()
        BadgeKind.STATUS -> if (dark) 0xFF3ED598.toInt() else 0xFF1FA463.toInt()
    }
    val bgAlpha = if (dark) 46 else 31
    return BadgeDrawable(kind, accent, bgAlpha, density)
}

private class BadgeDrawable(
    private val kind: BadgeKind,
    accent: Int,
    private val bgAlpha: Int,
    density: Float,
) : Drawable() {
    private val sizePx = (38f * density).roundToInt().coerceAtLeast(1)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(bgAlpha, Color.red(accent), Color.green(accent), Color.blue(accent))
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = accent
    }

    private val rect = RectF()
    private val scratchPath = Path()

    override fun getIntrinsicWidth(): Int = sizePx

    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val w = bounds.width().takeIf { it > 0 }?.toFloat() ?: sizePx.toFloat()
        val h = bounds.height().takeIf { it > 0 }?.toFloat() ?: sizePx.toFloat()
        val cx = bounds.left + w / 2f
        val cy = bounds.top + h / 2f
        val boxSize = minOf(w, h)
        val radius = boxSize * (10f / 38f)

        rect.set(cx - boxSize / 2f, cy - boxSize / 2f, cx + boxSize / 2f, cy + boxSize / 2f)
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val iconSize = boxSize * (20f / 38f)
        val scale = iconSize / 24f
        val saved = canvas.save()
        canvas.translate(cx - iconSize / 2f, cy - iconSize / 2f)
        canvas.scale(scale, scale)
        drawIcon(canvas)
        canvas.restoreToCount(saved)
    }

    private fun drawIcon(canvas: Canvas) {
        when (kind) {
            BadgeKind.AD -> {
                buildShieldPath(scratchPath)
                canvas.drawPath(scratchPath, strokePaint)
                canvas.drawLine(3f, 3f, 21f, 21f, strokePaint)
            }
            BadgeKind.BLOAT -> {
                drawRoundedCell(canvas, 3f, 3f)
                drawRoundedCell(canvas, 14f, 3f)
                drawRoundedCell(canvas, 14f, 14f)
                drawRoundedCell(canvas, 3f, 14f)
            }
            BadgeKind.POPUP -> {
                scratchPath.reset()
                scratchPath.moveTo(6f, 9f)
                rect.set(6f, 3f, 18f, 15f)
                scratchPath.arcTo(rect, 180f, 180f, false)
                scratchPath.lineTo(18f, 13.5f)
                scratchPath.lineTo(20f, 16.5f)
                scratchPath.lineTo(4f, 16.5f)
                scratchPath.lineTo(6f, 13.5f)
                scratchPath.close()
                canvas.drawPath(scratchPath, strokePaint)
                rect.set(10f, 17.5f, 14f, 21.5f)
                canvas.drawArc(rect, 0f, 180f, false, strokePaint)
                canvas.drawLine(3f, 3f, 21f, 21f, strokePaint)
            }
            BadgeKind.MISC -> {
                canvas.drawLine(21f, 5f, 14f, 5f, strokePaint)
                canvas.drawLine(10f, 5f, 3f, 5f, strokePaint)
                canvas.drawLine(14f, 3f, 14f, 7f, strokePaint)
                canvas.drawLine(21f, 12f, 12f, 12f, strokePaint)
                canvas.drawLine(8f, 12f, 3f, 12f, strokePaint)
                canvas.drawLine(8f, 10f, 8f, 14f, strokePaint)
                canvas.drawLine(21f, 19f, 16f, 19f, strokePaint)
                canvas.drawLine(12f, 19f, 3f, 19f, strokePaint)
                canvas.drawLine(16f, 17f, 16f, 21f, strokePaint)
            }
            BadgeKind.STATUS -> {
                buildShieldPath(scratchPath)
                canvas.drawPath(scratchPath, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(9f, 12f)
                scratchPath.lineTo(11f, 14f)
                scratchPath.lineTo(15.5f, 9.5f)
                canvas.drawPath(scratchPath, strokePaint)
            }
        }
    }

    private fun drawRoundedCell(canvas: Canvas, x: Float, y: Float) {
        rect.set(x, y, x + 7f, y + 7f)
        canvas.drawRoundRect(rect, 1.5f, 1.5f, strokePaint)
    }

    private fun buildShieldPath(path: Path) {
        path.reset()
        path.moveTo(12f, 21f)
        path.quadTo(19f, 17.5f, 19f, 11.5f)
        path.lineTo(19f, 5.5f)
        path.lineTo(12f, 3f)
        path.lineTo(5f, 5.5f)
        path.lineTo(5f, 11.5f)
        path.quadTo(5f, 17.5f, 12f, 21f)
        path.close()
    }

    override fun setAlpha(alpha: Int) {
        bgPaint.alpha = (bgAlpha * alpha) / 255
        strokePaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bgPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
