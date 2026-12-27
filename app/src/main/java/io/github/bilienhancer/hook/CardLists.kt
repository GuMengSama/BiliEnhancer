package io.github.bilienhancer.hook

import android.view.View
import android.view.ViewGroup
import io.github.bilienhancer.core.HOST_POST_GAP
import io.github.bilienhancer.core.cardGap
import io.github.bilienhancer.core.cardRadius
import kotlin.math.roundToInt

private const val FEED = "com.bilibili.pegasus.widget.PegasusTintRecyclerView"

/** Styles [list] as it shows, each time it does. False when it is not a list of cards. [fail] takes what goes wrong later. */
internal fun styleCards(list: ViewGroup, fail: (Throwable) -> Unit): Boolean {
    val density = list.resources.displayMetrics.density
    val radius = cardRadius.value * density
    val gap = (cardGap.value * density).roundToInt()
    when {
        list.javaClass.name == FEED -> if (!styleFeed(list, radius, gap, fail)) return false
        list.isFollowing() -> if (list.background !is PostCards) {
            list.setPadding(gap, list.paddingTop, gap, list.paddingBottom)
            list.background = PostCards(list, radius, fail)
            spacePosts(list, gap - (HOST_POST_GAP * density).roundToInt())
        }
        else -> return false
    }
    return true
}

/** Adds [extra] above each post. Its first part is the one with the author, a kind of row the list reuses only for that. */
private fun spacePosts(list: ViewGroup, extra: Int) {
    val author = list.resources.hostResourceId("dy_following_card_header", "id", list.context.packageName)
    if (author == 0) return
    // A child is added before it is measured, so this costs no second layout.
    list.setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
        override fun onChildViewAdded(parent: View, child: View) {
            if ((child as? ViewGroup)?.getChildAt(0)?.id == author) (child.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = extra
        }

        override fun onChildViewRemoved(parent: View, child: View) = Unit
    })
}

/** The posts of 关注. Other pages have a list of the same id, and so do the rows in some posts. */
private fun ViewGroup.isFollowing(): Boolean {
    if (id == View.NO_ID || id != resources.hostResourceId("dy_list", "id", context.packageName)) return false
    val page = resources.hostResourceId("dy_fragment_container", "id", context.packageName)
    val around = generateSequence(parent) { it.parent }.filterIsInstance<View>().map { it.id }
    return page != 0 && around.firstOrNull { it == page || it == id } == page
}

/** The host's RecyclerView is not on the module's class path. */
internal fun ViewGroup.itemDecorations(): List<Any> {
    val at = javaClass.getMethod("getItemDecorationAt", Int::class.javaPrimitiveType)
    return List(javaClass.getMethod("getItemDecorationCount").invoke(this) as Int) { at.invoke(this, it)!! }
}
