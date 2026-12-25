package io.github.bilienhancer.core

import java.util.IdentityHashMap

/** A menu row or tile on the drawn page. [token] is null for an item the page cannot name; [tappable] is false for that and for a protected item. */
data class MineCanvasItem(
    val title: String,
    val icon: String,
    val token: String?,
    val marked: Boolean,
    val tappable: Boolean,
) {
    /** Whether a tap on the tile or row toggles it: the module must reach the framework to save, and the item must be hideable. */
    fun clickable(connected: Boolean): Boolean = connected && tappable
}

/** A section heading with its bulk toggle: [tokens] are the group's hideable items, [clearTokens] also drops any whole-group token on 全显. */
data class MineSectionTitle(
    val text: String,
    val tokens: Set<String>,
    val allHidden: Boolean,
    val clearTokens: Set<String> = tokens,
) {
    /** Whether the heading offers 全藏/全显 at all. */
    val bulk: Boolean get() = tokens.isNotEmpty()

    /** [hidden] after the toggle: every token shown when all were hidden, else every item hidden. */
    fun toggled(hidden: Set<String>): Set<String> =
        if (allHidden) hidden - clearTokens else hidden + tokens
}

/** One drawn piece of the Mine page, top to bottom. A block's [marked] is true only in the edit view for a hidden block. */
sealed interface MineCanvasBlock {
    data class TopBar(val buttons: List<Button>) : MineCanvasBlock {
        data class Button(val block: MineBlock, val marked: Boolean) {
            val token: String get() = block.token
            val icon: String get() = MineIcons.topKey(block)
        }
    }

    /** The signed-in header and counts row, which hold the account's own data and so are never hidden. */
    data object Header : MineCanvasBlock

    data class VipBanner(val marked: Boolean) : MineCanvasBlock {
        val token: String get() = MineBlock.VIP_BANNER.token
    }

    data class LiveTip(val marked: Boolean) : MineCanvasBlock {
        val token: String get() = MineBlock.LIVE_TIP.token
    }

    data class CreatorBanner(val title: String, val subtitle: String, val buttonText: String, val marked: Boolean) : MineCanvasBlock {
        val token: String get() = MineBlock.CREATOR.token
    }

    /** The 推荐更新 or 运营通知 card: [block] is [MineBlock.COMPOSE] or [MineBlock.NOTICE]. */
    data class Card(val block: MineBlock, val title: String, val marked: Boolean) : MineCanvasBlock {
        val token: String get() = block.token
    }

    /** Tiles in rows of [MineLayout.GRID_COLUMNS]. */
    data class Grid(val title: MineSectionTitle?, val rows: List<List<MineCanvasItem>>) : MineCanvasBlock

    data class Rows(val title: MineSectionTitle?, val items: List<MineCanvasItem>) : MineCanvasBlock
}

/**
 * Which blocks the Mine page draws and how. The edit view shows every block and marks the hidden ones. The preview drops
 * hidden blocks and items and refills the grid rows, as the host does once purified: its groups and items are those
 * [MinePurifier.filterGroups] leaves, so the preview and the host cannot disagree on which group goes.
 */
object MineLayout {
    const val GRID_COLUMNS = 4

    fun of(snapshot: MineSnapshot, hidden: Set<String>, preview: Boolean): List<MineCanvasBlock> {
        val out = ArrayList<MineCanvasBlock>()
        out += MineCanvasBlock.TopBar(
            snapshot.topBar.mapNotNull { block ->
                val isHidden = block.token in hidden
                if (preview && isHidden) null else MineCanvasBlock.TopBar.Button(block, marked = isHidden && !preview)
            },
        )
        out += MineCanvasBlock.Header
        if (snapshot.hasVipBanner) shown(MineBlock.VIP_BANNER, hidden, preview)?.let { out += MineCanvasBlock.VipBanner(it) }
        if (snapshot.hasLiveTip) shown(MineBlock.LIVE_TIP, hidden, preview)?.let { out += MineCanvasBlock.LiveTip(it) }
        for (group in groupsOf(snapshot, hidden, preview)) groupBlock(group, hidden, preview)?.let { out += it }
        return out
    }

    /** Every group in the edit view; in the preview the groups, and their items, that the purifier leaves. */
    private fun groupsOf(snapshot: MineSnapshot, hidden: Set<String>, preview: Boolean): List<MineSnapshotGroup> {
        if (!preview) return snapshot.groups
        val adapter = SnapshotAdapter()
        return MinePurifier.filterGroups(adapter, snapshot.groups, hidden).groups.map { it.copy(items = adapter.itemsOf(it).orEmpty()) }
    }

    /** Lets [MinePurifier] read a snapshot; the items it keeps are held here, as the snapshot itself never changes. */
    private class SnapshotAdapter : MineGroupAdapter<MineSnapshotGroup, MineSnapshotItem> {
        private val kept = IdentityHashMap<MineSnapshotGroup, List<MineSnapshotItem>>()

        override fun itemsOf(group: MineSnapshotGroup): List<MineSnapshotItem> = kept[group] ?: group.items

        override fun setItems(group: MineSnapshotGroup, items: List<MineSnapshotItem>) {
            kept[group] = items
        }

        override fun uriOf(item: MineSnapshotItem): String = item.uri

        override fun idOf(item: MineSnapshotItem): Long = item.id

        override fun moduleTypeOf(group: MineSnapshotGroup): Int = group.moduleType

        override fun gwTypeOf(group: MineSnapshotGroup): Int = group.gwType
    }

    /** How many blocks and items the edit view marks as 已隐藏. */
    fun markedCount(snapshot: MineSnapshot, hidden: Set<String>): Int =
        of(snapshot, hidden, preview = false).sumOf { block ->
            when (block) {
                is MineCanvasBlock.TopBar -> block.buttons.count { it.marked }
                MineCanvasBlock.Header -> 0
                is MineCanvasBlock.VipBanner -> if (block.marked) 1 else 0
                is MineCanvasBlock.LiveTip -> if (block.marked) 1 else 0
                is MineCanvasBlock.CreatorBanner -> if (block.marked) 1 else 0
                is MineCanvasBlock.Card -> if (block.marked) 1 else 0
                is MineCanvasBlock.Grid -> block.rows.sumOf { row -> row.count { it.marked } }
                is MineCanvasBlock.Rows -> block.items.count { it.marked }
            }
        }

    /** The hideable tokens of [group]: its items that are not protected and can be named. */
    fun hideableTokens(group: MineSnapshotGroup): Set<String> =
        group.items.mapNotNull { item -> if (isProtectedItem(item)) null else item.token }.toSet()

    /** Whether [hidden] hides what [token] names on the page. */
    fun isHidden(snapshot: MineSnapshot, hidden: Set<String>, token: String): Boolean =
        token in hidden || groupHiddenWith(snapshot, hidden, token) != null

    /**
     * [hidden] with what [token] names hidden or shown. Showing one item of a group the creator block hides as a whole
     * leaves the group's other items hidden by their own tokens.
     */
    fun with(snapshot: MineSnapshot, hidden: Set<String>, token: String, hide: Boolean): Set<String> {
        if (hide) return hidden + token
        val group = groupHiddenWith(snapshot, hidden, token) ?: return hidden - token
        return hidden - MineBlock.CREATOR.token + hideableTokens(group) - token
    }

    /** The group whose items the creator block hides together, when [token] is one of them. */
    private fun groupHiddenWith(snapshot: MineSnapshot, hidden: Set<String>, token: String): MineSnapshotGroup? =
        snapshot.groups.firstOrNull { MinePurifier.hidesAllItems(it.moduleType, hidden) && token in hideableTokens(it) }

    fun isProtectedItem(item: MineSnapshotItem): Boolean = item.protected || MineTargets.isProtectedUri(item.uri)

    /** Null when the preview drops [block], else whether the edit view marks it. */
    private fun shown(block: MineBlock, hidden: Set<String>, preview: Boolean): Boolean? {
        val isHidden = block.token in hidden
        return if (preview && isHidden) null else isHidden && !preview
    }

    /** Whether the edit view marks a card group's [block]. The preview has already lost the groups the purifier removes. */
    private fun marked(block: MineBlock, hidden: Set<String>, preview: Boolean): Boolean = !preview && block.token in hidden

    private fun groupBlock(group: MineSnapshotGroup, hidden: Set<String>, preview: Boolean): MineCanvasBlock? =
        when (val card = MinePurifier.cardBlockOf(group.moduleType, group.gwType, group.items.isNotEmpty())) {
            MineBlock.CREATOR ->
                MineCanvasBlock.CreatorBanner(
                    group.bannerTitle.ifBlank { "发布你的第一个视频" },
                    group.bannerSubtitle,
                    group.buttonText.ifBlank { "有奖发布" },
                    marked(MineBlock.CREATOR, hidden, preview),
                )
            MineBlock.COMPOSE, MineBlock.NOTICE -> card(group, card, hidden, preview)
            else -> when {
                (group.style == 1 || group.style == 3) && group.items.isNotEmpty() ->
                    MineCanvasBlock.Grid(title(group, hidden), items(group, hidden, preview).chunked(GRID_COLUMNS))
                group.style == 2 -> MineCanvasBlock.Rows(title(group, hidden), items(group, hidden, preview))
                else -> null
            }
        }

    private fun card(group: MineSnapshotGroup, block: MineBlock, hidden: Set<String>, preview: Boolean): MineCanvasBlock {
        val fallback = if (block == MineBlock.COMPOSE) "推荐更新卡片" else "运营通知卡片"
        return MineCanvasBlock.Card(block, group.bannerTitle.ifBlank { group.title.ifBlank { fallback } }, marked(block, hidden, preview))
    }

    private fun title(group: MineSnapshotGroup, hidden: Set<String>): MineSectionTitle? {
        if (group.title.isBlank()) return null
        val items = hideableTokens(group)
        val allHidden = MinePurifier.hidesAllItems(group.moduleType, hidden) || items.all { it in hidden }
        val clear = if (group.moduleType == MinePurifier.MODULE_CREATOR && items.isNotEmpty()) items + MineBlock.CREATOR.token else items
        return MineSectionTitle(group.title, items, allHidden = items.isNotEmpty() && allHidden, clearTokens = clear)
    }

    private fun items(group: MineSnapshotGroup, hidden: Set<String>, preview: Boolean): List<MineCanvasItem> =
        MinePurifier.hidesAllItems(group.moduleType, hidden).let { all -> group.items.map { item(it, all, hidden, preview) } }

    private fun item(item: MineSnapshotItem, allHidden: Boolean, hidden: Set<String>, preview: Boolean): MineCanvasItem {
        val token = item.token
        val protected = isProtectedItem(item)
        return MineCanvasItem(
            title = item.title,
            icon = item.icon,
            token = token,
            marked = !preview && !protected && (allHidden || token != null && token in hidden),
            tappable = token != null && !protected,
        )
    }
}
