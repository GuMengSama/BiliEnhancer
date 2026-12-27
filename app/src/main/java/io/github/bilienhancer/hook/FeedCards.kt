package io.github.bilienhancer.hook

import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import io.github.bilienhancer.core.CardMaterialStyle
import io.github.bilienhancer.core.HOST_CARD_GAP
import io.github.bilienhancer.core.cardMaterial
import java.lang.reflect.Field
import kotlin.math.roundToInt

/** False in the single column style, whose rows have no space between them to float in. */
internal fun styleFeed(list: ViewGroup, radius: Float, gap: Int, fail: (Throwable) -> Unit): Boolean {
    if (isSingleColumn(list.javaClass.classLoader!!)) return false
    if (list.getTag(STYLED) != null) return true
    val cards = FeedCards(list, radius, gap, fail)
    list.setTag(STYLED, true)
    // A child is added after its column is known and before it is measured, so this costs no second layout.
    list.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
        override fun onChildViewAdded(parent: View, child: View) = try {
            cards.style(child)
        } catch (t: Throwable) {
            list.setOnHierarchyChangeListener(null)
            fail(t)
        }

        override fun onChildViewRemoved(parent: View, child: View) = Unit
    })
    return true
}

/** Adds [extra] to the padding at both sides. The host sets its own after the list shows, and may again later. */
private fun keepWider(list: ViewGroup, extra: Int) {
    var widened = -1
    list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        if (list.paddingLeft == widened) return@addOnLayoutChangeListener
        widened = list.paddingLeft + extra
        // A list that is being laid out takes no new layout request.
        list.post {
            if (list.paddingLeft != widened) list.setPadding(list.paddingLeft + extra, list.paddingTop, list.paddingRight + extra, list.paddingBottom)
        }
    }
}

private val STYLED = "floating cards".hashCode() or (0x7f shl 24)

private fun isSingleColumn(loader: ClassLoader): Boolean {
    val style = loader.loadClass("com.bilibili.app.comm.list.common.feed.PegasusStyle")
    return loader.loadClass("com.bilibili.app.comm.list.common.feed.PegasusStyleKt").declaredMethods
        .first { it.name == "currentIsSingleColumn" }.invoke(null, style.getField("INSTANCE").get(null)) as Boolean
}

/**
 * The host's own spacing of the feed. It also paints a white box with small corners and a shadow behind each card, which
 * would stick out of the round ones. [shadowOff] is the flag that turns this off: the only boolean next to the two paints.
 */
private class HostSpacing(private val decoration: Any, private val shadowOff: Field) {
    fun dropShadow() {
        shadowOff.isAccessible = true
        shadowOff.setBoolean(decoration, true)
    }

    /** What it leaves below [card], which depends on the width of the window. Null when it does not say. */
    fun below(card: View, list: ViewGroup): Int? = runCatching {
        val offsets = Rect()
        decoration.javaClass.methods.first { it.name == "getItemOffsets" && it.parameterCount == 4 }.invoke(decoration, offsets, card, list, null)
        offsets.bottom
    }.getOrNull()?.takeIf { it > 0 }

    companion object {
        fun of(list: ViewGroup): HostSpacing? = list.itemDecorations().firstNotNullOfOrNull { decoration ->
            val fields = decoration.javaClass.declaredFields
            if (fields.count { it.type == Paint::class.java } != 2) return@firstNotNullOfOrNull null
            fields.singleOrNull { it.type == Boolean::class.javaPrimitiveType }?.let { HostSpacing(decoration, it) }
        }
    }
}

/** What the host lays behind a card's text, below the cover. */
private val BOXES = listOf("TintView", "TintConstraintLayout", "TintLinearLayout").map { "com.bilibili.magicasakura.widgets.$it" }

private class FeedCards(private val list: ViewGroup, private val radius: Float, private val gap: Int, private val fail: (Throwable) -> Unit) : ViewOutlineProvider() {
    private val material = CardMaterialStyle.entries[cardMaterial.value]

    /** As for the glass of the bottom bar. */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S_V2)
    private val fills = material != CardMaterialStyle.ORIGINAL && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && !isLowRam(list.context)
    private val theme = NightTheme(list.javaClass.classLoader!!)

    /** What to add on each side of a card. Set with the first one. */
    private var margin = -1
    private val bannerId = list.resources.hostResourceId("banner", "id", list.context.packageName)
    private val coverBoxId = list.resources.hostResourceId("cover_layout", "id", list.context.packageName)
    private val coverId = list.resources.hostResourceId("cover", "id", list.context.packageName)

    override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)

    fun style(child: View) {
        round(child)
        if (fills && child is ViewGroup && child.outlineProvider === this) fill(child)
    }

    /** Recycled children keep the style, so each is styled once. */
    private fun round(child: View) {
        if (child.outlineProvider === this) return
        val banner = child.part(bannerId)
        val shape = banner ?: child
        if (shape.outlineProvider === this || banner == null && !isCard(child)) return
        val params = child.layoutParams as ViewGroup.MarginLayoutParams
        if (margin < 0) makeRoom(child)
        params.setMargins(params.leftMargin + margin, params.topMargin + margin, params.rightMargin + margin, params.bottomMargin + margin)
        shape.outlineProvider = this
        shape.clipToOutline = true
        // The banner is a picture that fills its box.
        if (banner != null) return
        val edge = CardEdge(child, radius, theme)
        child.overlay.add(edge)
        child.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ -> edge.setBounds(0, 0, right - left, bottom - top) }
        // Its small corners lie outside the card's round ones, so this only saves clipping each frame twice.
        child.part(coverBoxId)?.clipToOutline = false
    }

    /** The host adds the box of a large card only as it needs it, so this looks each time. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun fill(card: ViewGroup) {
        val children = (0 until card.childCount).map(card::getChildAt)
        val cover = children.firstOrNull { it.id == coverBoxId } ?: children.firstOrNull { it.id == coverId } ?: return
        for (box in children) {
            if (box.background == null || box.background is CardMaterial || box.javaClass.name !in BOXES) continue
            box.background = CardMaterial(box, cover, renderNodeOf(cover) ?: return, theme, fail)
        }
    }

    /** The host adds its decoration before the first card, but maybe after the list shows. */
    private fun makeRoom(first: View) {
        val host = HostSpacing.of(list)
        val hostGap = host?.below(first, list) ?: (HOST_CARD_GAP * list.resources.displayMetrics.density).roundToInt()
        host?.dropShadow()
        // The host leaves its gap between cards and at both edges. Half of the rest goes around each card and to the edges.
        margin = ((gap - hostGap) / 2f).roundToInt().coerceAtLeast(0)
        keepWider(list, margin)
    }

    private fun View.part(id: Int): View? = if (id == 0) null else findViewById(id)

    /** The rows that are no cards, such as the one that says more is loading, have the color of the page or none. */
    private fun isCard(child: View): Boolean = child.background.let { it != null && it !is ColorDrawable } || spanSize(child) == 1

    private fun spanSize(child: View): Any? = child.layoutParams.let { it.javaClass.getMethod("getSpanSize").invoke(it) }
}
