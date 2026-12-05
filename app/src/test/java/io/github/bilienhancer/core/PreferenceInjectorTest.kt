package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Test

/** A group that keeps its children sorted like androidx.preference.PreferenceGroup: order, then title. */
private class Node(
    var title: String,
    val fragment: String? = null,
    val key: String? = null,
    var order: Int = Int.MAX_VALUE,
) : Comparable<Node> {
    var parent: Node? = null
    val children = ArrayList<Node>()

    override fun compareTo(other: Node): Int = when {
        order != other.order -> order.compareTo(other.order)
        else -> title.compareTo(other.title, ignoreCase = true)
    }

    /** Same as inflating XML with ordering-as-added: each child gets the next order. */
    fun inflate(vararg nodes: Node): Node {
        for (n in nodes) {
            if (n.order == Int.MAX_VALUE) n.order = children.size
            n.parent = this
            children.add(n)
        }
        return this
    }

    fun titles(): List<String> = children.map { it.title }
}

private object FakeTree : PreferenceTree<Node> {
    override fun children(node: Node) = node.children.toList()
    override fun fragmentOf(node: Node) = node.fragment
    override fun keyOf(node: Node) = node.key
    override fun parentOf(node: Node) = node.parent
    override fun orderOf(node: Node) = node.order
    override fun setOrder(node: Node, order: Int) {
        node.order = order
    }

    override fun add(group: Node, node: Node) {
        var at = group.children.binarySearch(node)
        if (at < 0) at = -at - 1
        node.parent = group
        group.children.add(at, node)
    }
}

class PreferenceInjectorTest {
    private val help = "com.bilibili.app.preferences.fragment.HelpFragment"
    private val wideHelp = "com.bilibili.app.preferences.fragment.WideHelpFragment"
    private val anchors = setOf(help, wideHelp)

    private fun insert(screen: Node) =
        PreferenceInjector.insertAfter(FakeTree, screen, anchors, "bilienhancer") { Node("BiliEnhancer", key = "bilienhancer") }

    @Test
    fun landsRightAfterTheAboutRowEvenWhenTheNextRowWouldWinATieOnTitle() {
        // Without making room, the new row ties on order with "Advanced", and the title "Advanced" sorts first.
        val category = Node("c").inflate(Node("反馈"), Node("关于哔哩哔哩", fragment = help), Node("Advanced"), Node("版本"))
        val screen = Node("screen").inflate(category)
        assertEquals(Injection.INSERTED, insert(screen))
        assertEquals(listOf("反馈", "关于哔哩哔哩", "BiliEnhancer", "Advanced", "版本"), category.titles())
    }

    @Test
    fun anchorAsTheLastRowGetsTheNewRowAfterIt() {
        val category = Node("c").inflate(Node("a"), Node("关于", fragment = help))
        assertEquals(Injection.INSERTED, insert(Node("screen").inflate(category)))
        assertEquals(listOf("a", "关于", "BiliEnhancer"), category.titles())
    }

    @Test
    fun tabletLayoutUsesTheWideHelpFragment() {
        val category = Node("c").inflate(Node("反馈"), Node("关于", fragment = wideHelp), Node("合作"))
        assertEquals(Injection.INSERTED, insert(Node("screen").inflate(category)))
        assertEquals(listOf("反馈", "关于", "BiliEnhancer", "合作"), category.titles())
    }

    @Test
    fun findsTheAnchorInANestedGroupAndLeavesOtherGroupsAlone() {
        val other = Node("other").inflate(Node("x"), Node("y"))
        val inner = Node("inner").inflate(Node("关于", fragment = help), Node("z"))
        val screen = Node("screen").inflate(other, Node("outer").inflate(inner))
        assertEquals(Injection.INSERTED, insert(screen))
        assertEquals(listOf("关于", "BiliEnhancer", "z"), inner.titles())
        assertEquals(listOf("x", "y"), other.titles())
    }

    @Test
    fun theNewRowGetsTheParentAndTheOrderOfASlotNobodyElseHas() {
        val category = Node("c").inflate(Node("关于", fragment = help), Node("b"), Node("c"))
        val screen = Node("screen").inflate(category)
        insert(screen)
        val orders = category.children.map { it.order }
        assertEquals(orders.toSet().size, orders.size)
        assertEquals(orders.sorted(), orders)
        val added = category.children.single { it.key == "bilienhancer" }
        assertSame(category, added.parent)
    }

    @Test
    fun doesNotInsertTwice() {
        val category = Node("c").inflate(Node("关于", fragment = help), Node("b"))
        val screen = Node("screen").inflate(category)
        assertEquals(Injection.INSERTED, insert(screen))
        assertEquals(Injection.ALREADY_THERE, insert(screen))
        assertEquals(listOf("关于", "BiliEnhancer", "b"), category.titles())
    }

    @Test
    fun reportsWhenThereIsNoAboutRowAndTouchesNothing() {
        val category = Node("c").inflate(Node("a"), Node("b"))
        assertEquals(Injection.NO_ANCHOR, insert(Node("screen").inflate(category)))
        assertEquals(listOf("a", "b"), category.titles())
        assertEquals(listOf(0, 1), category.children.map { it.order })
    }

    @Test
    fun anchorWithDefaultOrderIsBestEffortAndStillAdded() {
        val about = Node("关于", fragment = help, order = Int.MAX_VALUE)
        val category = Node("c")
        about.parent = category
        category.children.add(about)
        assertEquals(Injection.INSERTED, insert(Node("screen").inflate(category)))
        assertNotNull(category.children.singleOrNull { it.key == "bilienhancer" })
    }
}
