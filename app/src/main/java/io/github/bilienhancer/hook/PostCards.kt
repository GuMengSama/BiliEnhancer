package io.github.bilienhancer.hook

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import java.lang.reflect.Field

private const val PART = "com.bilibili.bplus.followinglist.vh.DyPressStateNotifyLayout"

/** From [top] to [bottom] in the list. */
internal class Card(val top: Float, var bottom: Float)

/**
 * The cards behind the [parts] of posts, given as top and bottom from first to last: a post is several rows of the list
 * without space between them. A card cut off by the list's edge goes [beyond] it, so that its corners stay out of sight.
 * [startsPost] says whether the first part does, and is asked only when its top is out of sight.
 */
internal fun postCards(parts: List<Pair<Float, Float>>, height: Int, beyond: Float, startsPost: () -> Boolean): List<Card> {
    val cards = ArrayList<Card>()
    for ((top, bottom) in parts) {
        val last = cards.lastOrNull()
        when {
            last == null -> cards.add(Card(if (top <= 0 && !startsPost()) top - beyond else top, bottom))
            top - last.bottom >= 1 -> cards.add(Card(top, bottom))
            else -> last.bottom = bottom
        }
    }
    cards.lastOrNull()?.let { if (it.bottom >= height) it.bottom += beyond }
    return cards
}

/** The background of [list], which draws one card behind each post. The list redraws it with every scroll step. */
internal class PostCards(private val list: ViewGroup, private val radius: Float, private val fail: (Throwable) -> Unit) : Drawable() {
    private val header = list.resources.hostResourceId("dy_following_card_header", "id", list.context.packageName)
    private val visited = list.resources.hostResourceId("dy_fl_video_uplist", "id", list.context.packageName)
    private val round = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = CardEdge(list, radius, NightTheme(list.javaClass.classLoader!!))
    private var host: HostColors? = null
    private var colors: ColorStateList? = null
    private var forwarded: ColorStateList? = null

    /** The colors the host's [decoration] paints behind a post and behind what the post forwards. */
    private class HostColors(private val decoration: Any, fields: List<Field>) {
        private val slots = fields.onEach { it.isAccessible = true }
        var post by Slot(0)
        var forwarded by Slot(1)

        private inner class Slot(private val index: Int) {
            operator fun getValue(owner: Any?, property: Any?) = slots[index].get(decoration) as ColorStateList?
            operator fun setValue(owner: Any?, property: Any?, color: ColorStateList?) = slots[index].set(decoration, color)
        }
    }

    /** Null until the host adds its decoration, which can be after the list shows. */
    private fun findHostColors(): HostColors? = list.itemDecorations().firstNotNullOfOrNull { decoration ->
        generateSequence<Class<*>>(decoration.javaClass) { it.superclass }.firstNotNullOfOrNull { type ->
            type.declaredFields.filter { it.type == ColorStateList::class.java }.takeIf { it.size == 2 }
        }?.let { fields -> HostColors(decoration, fields.sortedBy { it.name }) }
    }

    override fun draw(canvas: Canvas) {
        try {
            takeColors()
            drawCards(canvas)
        } catch (t: Throwable) {
            colors?.let { host?.post = it }
            forwarded?.let { host?.forwarded = it }
            list.post { list.background = null }
            fail(t)
        }
    }

    /** The host paints its square boxes over this, in colors it sets again with each theme. */
    private fun takeColors() {
        val host = host ?: findHostColors()?.also { host = it } ?: return
        val current = host.post
        if (current === CLEAR || current == null) return
        colors = current
        host.post = CLEAR
        // It is the color of the page, so at full strength it would cut the card in two.
        forwarded = host.forwarded
        host.forwarded = forwarded?.withAlpha(0x80)
    }

    private fun drawCards(canvas: Canvas) {
        val colors = colors ?: return
        val parts = (0 until list.childCount).map(list::getChildAt).filter { it.javaClass.name == PART && it.height > 0 }.sortedBy(View::getTop)
        val first = parts.firstOrNull() ?: return
        val cards = postCards(parts.map { it.y to it.y + it.height }, list.height, 2 * radius) {
            header != 0 && first.findViewById<View>(header) != null
        }
        parts.forEach(::roundOwnBox)
        val pressed = parts.firstOrNull { it.isPressed }
        for (card in cards) {
            val held = pressed != null && pressed.y >= card.top && pressed.y < card.bottom
            paint.color = if (held) colors.getColorForState(PRESSED, colors.defaultColor) else colors.getColorForState(intArrayOf(), colors.defaultColor)
            canvas.drawRoundRect(first.left.toFloat(), card.top, first.right.toFloat(), card.bottom, radius, radius, paint)
            edge.draw(canvas, first.left.toFloat(), card.top, first.right.toFloat(), card.bottom)
        }
    }

    /** 最常访问 is a card of one part that paints a box of its own over the card. */
    private fun roundOwnBox(part: View) {
        val box = (part as ViewGroup).getChildAt(0) ?: return
        if (visited == 0 || box.id != visited || box.outlineProvider === round) return
        box.outlineProvider = round
        box.clipToOutline = true
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        val PRESSED = intArrayOf(android.R.attr.state_pressed)
        val CLEAR: ColorStateList = ColorStateList.valueOf(Color.TRANSPARENT)
    }
}
