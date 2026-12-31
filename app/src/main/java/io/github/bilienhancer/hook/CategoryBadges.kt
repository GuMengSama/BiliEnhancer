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
import androidx.core.graphics.withTranslation
import io.github.bilienhancer.core.Category
import kotlin.math.roundToInt

internal fun categoryBadge(context: Context, category: Category): Drawable {
    val kind = when (category) {
        Category.STARTUP -> BadgeKind.STARTUP
        Category.PRIVACY -> BadgeKind.PRIVACY
        Category.APPEARANCE -> BadgeKind.APPEARANCE
        Category.DEBUG -> BadgeKind.DEBUG
        Category.HOME -> BadgeKind.HOME
        Category.SEARCH -> BadgeKind.SEARCH
        Category.PLAYER -> BadgeKind.PLAYER
        Category.REGION -> BadgeKind.REGION
        Category.STORY -> BadgeKind.STORY
        Category.LIVE -> BadgeKind.LIVE
        Category.COMMENTS -> BadgeKind.COMMENTS
        Category.DYNAMIC -> BadgeKind.DYNAMIC
        Category.MINE -> BadgeKind.MINE
    }
    return createBadge(context, kind)
}

internal fun settingsStyleBadge(context: Context): Drawable = createBadge(context, BadgeKind.SETTINGS_STYLE)

internal fun restartBadge(context: Context): Drawable = createBadge(context, BadgeKind.RESTART)

internal fun statusBadge(context: Context): Drawable = createBadge(context, BadgeKind.STATUS)

internal fun homeBadge(context: Context): Drawable = createBadge(context, BadgeKind.MODULE_HOME)

private enum class BadgeKind {
    STATUS,
    RESTART,
    MODULE_HOME,
    STARTUP,
    PRIVACY,
    APPEARANCE,
    DEBUG,
    HOME,
    SEARCH,
    PLAYER,
    REGION,
    STORY,
    LIVE,
    COMMENTS,
    DYNAMIC,
    MINE,
    SETTINGS_STYLE,
}

private fun createBadge(context: Context, kind: BadgeKind): Drawable {
    val res = context.resources
    val density = res?.displayMetrics?.density?.takeIf { it > 0f } ?: 1f
    val dark = ((res?.configuration?.uiMode ?: 0) and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val accent = when (kind) {
        BadgeKind.STARTUP, BadgeKind.PRIVACY, BadgeKind.APPEARANCE, BadgeKind.DEBUG -> if (dark) 0xFF66A3FF.toInt() else 0xFF2E6FD9.toInt()
        BadgeKind.HOME, BadgeKind.SEARCH, BadgeKind.PLAYER, BadgeKind.REGION, BadgeKind.STORY, BadgeKind.LIVE, BadgeKind.COMMENTS, BadgeKind.DYNAMIC, BadgeKind.MINE ->
            if (dark) 0xFFFF75A0.toInt() else 0xFFD93870.toInt()
        BadgeKind.STATUS, BadgeKind.RESTART, BadgeKind.MODULE_HOME, BadgeKind.SETTINGS_STYLE -> if (dark) 0xFF3ED598.toInt() else 0xFF16A37F.toInt()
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
        canvas.withTranslation(cx - iconSize / 2f, cy - iconSize / 2f) {
            scale(scale, scale)
            drawIcon(this)
        }
    }

    private fun drawIcon(canvas: Canvas) {
        when (kind) {
            BadgeKind.STARTUP -> {
                canvas.drawLine(12f, 3f, 12f, 12f, strokePaint)
                rect.set(4f, 4.5f, 20f, 20.5f)
                canvas.drawArc(rect, -45f, 270f, false, strokePaint)
            }
            BadgeKind.PRIVACY -> {
                rect.set(4f, 11f, 20f, 21f)
                canvas.drawRoundRect(rect, 2f, 2f, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(8f, 11f)
                scratchPath.lineTo(8f, 7f)
                rect.set(8f, 3f, 16f, 11f)
                scratchPath.arcTo(rect, 180f, 180f, false)
                scratchPath.lineTo(16f, 11f)
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.APPEARANCE -> {
                scratchPath.reset()
                scratchPath.moveTo(12f, 3f)
                scratchPath.lineTo(14f, 10f)
                scratchPath.lineTo(21f, 12f)
                scratchPath.lineTo(14f, 14f)
                scratchPath.lineTo(12f, 21f)
                scratchPath.lineTo(10f, 14f)
                scratchPath.lineTo(3f, 12f)
                scratchPath.lineTo(10f, 10f)
                scratchPath.close()
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.DEBUG -> {
                scratchPath.reset()
                scratchPath.moveTo(4f, 17f)
                scratchPath.lineTo(10f, 11f)
                scratchPath.lineTo(4f, 5f)
                canvas.drawPath(scratchPath, strokePaint)
                canvas.drawLine(12f, 19f, 20f, 19f, strokePaint)
            }
            BadgeKind.HOME, BadgeKind.MODULE_HOME -> {
                scratchPath.reset()
                scratchPath.moveTo(3f, 10.5f)
                scratchPath.lineTo(12f, 3f)
                scratchPath.lineTo(21f, 10.5f)
                canvas.drawPath(scratchPath, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(5f, 9f)
                scratchPath.lineTo(5f, 20f)
                scratchPath.lineTo(19f, 20f)
                scratchPath.lineTo(19f, 9f)
                canvas.drawPath(scratchPath, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(9.5f, 20f)
                scratchPath.lineTo(9.5f, 14f)
                scratchPath.lineTo(14.5f, 14f)
                scratchPath.lineTo(14.5f, 20f)
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.SEARCH -> {
                canvas.drawCircle(11f, 11f, 7f, strokePaint)
                canvas.drawLine(21f, 21f, 16.65f, 16.65f, strokePaint)
            }
            BadgeKind.PLAYER, BadgeKind.STORY -> {
                val portrait = kind == BadgeKind.STORY
                if (portrait) rect.set(5.5f, 2.5f, 18.5f, 21.5f) else rect.set(3f, 3f, 21f, 21f)
                canvas.drawRoundRect(rect, 2.5f, 2.5f, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(10f, 8.5f)
                scratchPath.lineTo(if (portrait) 15.5f else 16f, 12f)
                scratchPath.lineTo(10f, 15.5f)
                scratchPath.close()
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.LIVE -> {
                rect.set(3f, 7f, 21f, 20f)
                canvas.drawRoundRect(rect, 2.5f, 2.5f, strokePaint)
                canvas.drawLine(8f, 3.5f, 12f, 7f, strokePaint)
                canvas.drawLine(16f, 3.5f, 12f, 7f, strokePaint)
            }
            BadgeKind.REGION -> {
                canvas.drawCircle(12f, 12f, 9f, strokePaint)
                canvas.drawLine(3f, 12f, 21f, 12f, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(12f, 3f)
                scratchPath.cubicTo(17f, 8f, 17f, 16f, 12f, 21f)
                scratchPath.cubicTo(7f, 16f, 7f, 8f, 12f, 3f)
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.COMMENTS -> {
                scratchPath.reset()
                scratchPath.moveTo(21f, 15f)
                rect.set(17f, 13f, 21f, 17f)
                scratchPath.arcTo(rect, 0f, 90f, false)
                scratchPath.lineTo(7f, 17f)
                scratchPath.lineTo(3f, 21f)
                scratchPath.lineTo(3f, 5f)
                rect.set(3f, 3f, 7f, 7f)
                scratchPath.arcTo(rect, 180f, 90f, false)
                scratchPath.lineTo(19f, 3f)
                rect.set(17f, 3f, 21f, 7f)
                scratchPath.arcTo(rect, 270f, 90f, false)
                scratchPath.close()
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.DYNAMIC -> {
                canvas.drawLine(4f, 7f, 20f, 7f, strokePaint)
                canvas.drawLine(4f, 12f, 16f, 12f, strokePaint)
                canvas.drawLine(4f, 17f, 20f, 17f, strokePaint)
            }
            BadgeKind.MINE -> {
                canvas.drawCircle(12f, 8f, 4f, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(4f, 21f)
                scratchPath.lineTo(4f, 20f)
                rect.set(4f, 16f, 12f, 24f)
                scratchPath.arcTo(rect, 180f, 90f, false)
                scratchPath.lineTo(16f, 16f)
                rect.set(12f, 16f, 20f, 24f)
                scratchPath.arcTo(rect, 270f, 90f, false)
                scratchPath.lineTo(20f, 21f)
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.STATUS -> {
                scratchPath.reset()
                scratchPath.moveTo(2f, 12f)
                scratchPath.lineTo(7f, 12f)
                scratchPath.lineTo(10f, 4f)
                scratchPath.lineTo(14f, 20f)
                scratchPath.lineTo(17f, 12f)
                scratchPath.lineTo(22f, 12f)
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.RESTART -> {
                rect.set(3f, 3f, 21f, 21f)
                canvas.drawArc(rect, 0f, 312f, false, strokePaint)
                scratchPath.reset()
                scratchPath.moveTo(21f, 3f)
                scratchPath.lineTo(21f, 8f)
                scratchPath.lineTo(16f, 8f)
                canvas.drawPath(scratchPath, strokePaint)
            }
            BadgeKind.SETTINGS_STYLE -> {
                canvas.drawCircle(12f, 12f, 9f, strokePaint)
                canvas.drawCircle(8.5f, 8f, 1f, strokePaint)
                canvas.drawCircle(13.5f, 6.5f, 1f, strokePaint)
                canvas.drawCircle(16.5f, 10.5f, 1f, strokePaint)
                canvas.drawCircle(7f, 13f, 1f, strokePaint)
            }
        }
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
