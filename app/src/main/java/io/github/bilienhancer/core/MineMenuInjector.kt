package io.github.bilienhancer.core

/** The slice of the host's mine-tab menu groups that [MineMenuInjector] edits. */
interface MineMenu<G : Any, I : Any> {
    fun itemsOf(group: G): MutableList<I>?
    fun uriOf(item: I): String?
}

enum class MineInjection { INSERTED, ALREADY_THERE, NO_TARGET }

object MineMenuInjector {
    /**
     * Inserts [create]'s item right before the first item matching [anchorUri], or appends it to the last group
     * with a mutable list when [anchorUri] is absent (for hosts that append the settings item afterward).
     */
    fun <G : Any, I : Any> insertBeforePreference(
        menu: MineMenu<G, I>,
        groups: List<G>,
        anchorUri: String,
        entryUri: String,
        create: () -> I,
    ): MineInjection {
        for (group in groups) {
            val items = menu.itemsOf(group) ?: continue
            if (items.any { menu.uriOf(it) == entryUri }) return MineInjection.ALREADY_THERE
        }
        var lastList: MutableList<I>? = null
        for (group in groups) {
            val items = menu.itemsOf(group) ?: continue
            lastList = items
            val anchorIndex = items.indexOfFirst { menu.uriOf(it) == anchorUri }
            if (anchorIndex >= 0) {
                items.add(anchorIndex, create())
                return MineInjection.INSERTED
            }
        }
        val fallback = lastList ?: return MineInjection.NO_TARGET
        fallback.add(create())
        return MineInjection.INSERTED
    }
}
