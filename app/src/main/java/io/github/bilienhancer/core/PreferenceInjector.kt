package io.github.bilienhancer.core

/** The slice of androidx.preference the injector needs. The host's classes are reached by reflection, see the hook package. */
interface PreferenceTree<N : Any> {
    /** Direct children as a snapshot. Empty for a node that is not a group. */
    fun children(node: N): List<N>
    fun fragmentOf(node: N): String?
    fun keyOf(node: N): String?
    fun parentOf(node: N): N?
    fun orderOf(node: N): Int
    fun setOrder(node: N, order: Int)
    fun add(group: N, node: N)
}

enum class Injection { INSERTED, ALREADY_THERE, NO_ANCHOR }

object PreferenceInjector {
    private const val DEFAULT_ORDER = Int.MAX_VALUE
    private const val MAX_DEPTH = 8

    /**
     * Puts [create]'s node into the group of the first preference whose fragment is in [anchorFragments], right
     * after it. A group keeps its children sorted by order then title, so the siblings after the anchor move up
     * by one to leave the slot free. Without that, the new node ties with the next sibling and the title decides.
     */
    fun <N : Any> insertAfter(
        tree: PreferenceTree<N>,
        screen: N,
        anchorFragments: Set<String>,
        key: String,
        create: (anchor: N) -> N,
    ): Injection {
        var anchor: N? = null
        var present = false
        fun scan(group: N, depth: Int) {
            for (child in tree.children(group)) {
                if (tree.keyOf(child) == key) present = true
                if (anchor == null && tree.fragmentOf(child) in anchorFragments) anchor = child
                if (depth < MAX_DEPTH) scan(child, depth + 1)
            }
        }
        scan(screen, 0)
        if (present) return Injection.ALREADY_THERE
        val found = anchor ?: return Injection.NO_ANCHOR
        val parent = tree.parentOf(found) ?: return Injection.NO_ANCHOR

        val node = create(found)
        val base = tree.orderOf(found)
        if (base != DEFAULT_ORDER) {
            for (sibling in tree.children(parent)) {
                val order = tree.orderOf(sibling)
                if (sibling !== found && order > base && order != DEFAULT_ORDER) tree.setOrder(sibling, order + 1)
            }
            tree.setOrder(node, base + 1)
        }
        tree.add(parent, node)
        return Injection.INSERTED
    }
}
