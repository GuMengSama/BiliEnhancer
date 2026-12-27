package io.github.bilienhancer.hook

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View

/** Whether the host shows its dark theme, which the system's own setting does not tell. Asked while the host draws, so it never throws. */
internal class NightTheme(loader: ClassLoader) {
    private val isNight = loader.loadClass("com.bilibili.lib.ui.util.MultipleThemeUtils").getMethod("isNightTheme", Context::class.java)

    fun isOn(context: Context) = runCatching { isNight.invoke(null, context) as Boolean }.getOrDefault(false)
}

/** A thin line just inside the edge of a card in [view]: the page is nearly as light as the card. */
internal class CardEdge(private val view: View, private val radius: Float, private val theme: NightTheme) : Drawable() {
    private val width = view.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    override fun draw(canvas: Canvas) = draw(canvas, bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())

    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float) {
        paint.color = if (theme.isOn(view.context)) NIGHT else DAY
        val half = width / 2
        canvas.drawRoundRect(left + half, top + half, right - half, bottom - half, radius - half, radius - half, paint)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val DAY = 0x1F000000
        const val NIGHT = 0x26FFFFFF
    }
}
