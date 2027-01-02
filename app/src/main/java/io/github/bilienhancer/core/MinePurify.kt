package io.github.bilienhancer.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Where a [MineBlock] sits on the Mine page. */
enum class MineBlockGroup { TOP_BAR, BANNER, SECTION }

/**
 * A fixed piece of the Mine page that is hidden as a whole. [id] is stable and stored in the hidden set as [token].
 * [viewIdName] is the host view's resource id name when the block is one view, null for a block that is a menu group.
 * [minimalHide] says whether the minimal preset hides it.
 */
enum class MineBlock(
    val id: String,
    val title: String,
    val shortTitle: String,
    val group: MineBlockGroup,
    val viewIdName: String?,
    val minimalHide: Boolean = false,
) {
    CAST("cast", "投屏", "投屏", MineBlockGroup.TOP_BAR, "mine_global_link_entrance", minimalHide = true),
    SCAN("scan", "扫一扫", "扫一扫", MineBlockGroup.TOP_BAR, "mine_scan"),
    THEME("theme", "个性装扮", "装扮", MineBlockGroup.TOP_BAR, "mine_theme_layout", minimalHide = true),

    /** A second button beside [THEME], from 9.25 on, which the server can show together with it or without it. */
    THEME_ENTRANCE("theme_entrance", "个性主题", "主题", MineBlockGroup.TOP_BAR, "mine_theme_entrance", minimalHide = true),
    DARK_MODE("dark", "切换夜间模式", "夜间", MineBlockGroup.TOP_BAR, "mine_day_night_setting"),
    MESSAGE("msg", "消息", "消息", MineBlockGroup.TOP_BAR, "mine_msg_entry_layout"),
    ANSWER("answer", "答题入口", "答题", MineBlockGroup.TOP_BAR, "answer_entry", minimalHide = true),
    VIP_BANNER("vip", "大会员卡片", "大会员", MineBlockGroup.BANNER, "mine_vip_layout_refactoring", minimalHide = true),
    CREATOR("creator", "创作推广卡片", "创作推广", MineBlockGroup.SECTION, null, minimalHide = true),
    LIVE_TIP("live_tip", "直播提醒横幅", "直播提醒", MineBlockGroup.SECTION, null, minimalHide = true),
    COMPOSE("compose", "推荐更新卡片", "推荐卡片", MineBlockGroup.SECTION, null, minimalHide = true),
    NOTICE("notice", "运营通知卡片", "运营通知", MineBlockGroup.SECTION, null, minimalHide = true),
    ;

    val token: String get() = "${MineTargets.BLOCK_PREFIX}$id"

    companion object {
        fun byId(id: String): MineBlock? = entries.firstOrNull { it.id == id }
    }
}

/**
 * The hidden set's vocabulary. A token is `block:<id>` for a [MineBlock], `item:<uri>` for a menu item with a uri, or
 * `item_id:<id>` for one without. The two entries BiliEnhancer needs to stay reachable are protected and never hidden.
 */
object MineTargets {
    const val BLOCK_PREFIX = "block:"
    const val ITEM_PREFIX = "item:"
    const val ITEM_ID_PREFIX = "item_id:"

    private val protectedUris = setOf(SettingsPoints.MINE_ENTRY_URI, SettingsPoints.MINE_PREFERENCE_URI)

    fun isProtectedUri(uri: String?): Boolean = uri != null && uri.trim() in protectedUris

    fun itemToken(uri: String?, id: Long): String? {
        val clean = uri?.trim().orEmpty()
        return when {
            clean.isNotEmpty() -> "$ITEM_PREFIX$clean"
            id != 0L -> "$ITEM_ID_PREFIX$id"
            else -> null
        }
    }

    fun isValidToken(token: String): Boolean =
        when {
            token.startsWith(BLOCK_PREFIX) -> MineBlock.byId(token.removePrefix(BLOCK_PREFIX)) != null
            token.startsWith(ITEM_PREFIX) -> token.removePrefix(ITEM_PREFIX).isNotEmpty()
            token.startsWith(ITEM_ID_PREFIX) -> token.removePrefix(ITEM_ID_PREFIX).toLongOrNull() != null
            else -> false
        }

    fun isProtectedToken(token: String): Boolean =
        token.startsWith(ITEM_PREFIX) && isProtectedUri(token.removePrefix(ITEM_PREFIX))

    /** The valid, unprotected tokens of [raw], one per line, in order. */
    fun parse(raw: String?): Set<String> =
        raw.orEmpty().lines().map { it.trim() }
            .filterTo(LinkedHashSet()) { it.isNotEmpty() && isValidToken(it) && !isProtectedToken(it) }

    fun encode(tokens: Collection<String>): String =
        tokens.map { it.trim() }.filter { isValidToken(it) && !isProtectedToken(it) }.distinct().joinToString("\n")
}

/** [icon] is a [MineIcons] key, or "" when the host showed no icon for the item. */
data class MineSnapshotItem(
    val id: Long,
    val title: String,
    val uri: String,
    val protected: Boolean = false,
    val icon: String = "",
) {
    val token: String? get() = MineTargets.itemToken(uri, id)
}

/**
 * Keys of the icons the host sends to the module app. A key is the host's remote icon URL, `local:<item id>` for an
 * icon that ships inside the host, or `top:<block id>` for a top-bar button.
 */
object MineIcons {
    const val MAX_BYTES = 256 * 1024

    private const val LOCAL_PREFIX = "local:"
    private const val TOP_PREFIX = "top:"

    fun topKey(block: MineBlock): String = "$TOP_PREFIX${block.id}"

    fun localKey(itemId: Long): String = "$LOCAL_PREFIX$itemId"

    fun isLocal(key: String): Boolean = key.startsWith(LOCAL_PREFIX)

    /** True for a key that is an image URL the host can fetch itself. */
    fun isRemote(key: String): Boolean = key.startsWith("http://") || key.startsWith("https://")

    /** Every key [snapshot] draws: its item icons and the picture of each top-bar button. */
    fun keysOf(snapshot: MineSnapshot): Set<String> {
        val keys = LinkedHashSet<String>()
        snapshot.topBar.mapTo(keys, ::topKey)
        snapshot.groups.forEach { group -> group.items.forEach { if (it.icon.isNotEmpty()) keys += it.icon } }
        return keys
    }

    /** The key of a host item: its remote [url] (`//x` read as https) when that is http or https, else `local:<id>` for a nonzero [iconResId] on an item with an id, else "". */
    fun itemKey(url: String?, iconResId: Int, itemId: Long): String {
        val clean = url?.trim().orEmpty().let { if (it.startsWith("//")) "https:$it" else it }
        return when {
            isRemote(clean) -> clean
            iconResId != 0 && itemId != 0L -> localKey(itemId)
            else -> ""
        }
    }

    /** A file name for [key]: the SHA-256 of its text, in hex. */
    fun fileName(key: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

data class MineSnapshotGroup(
    val title: String,
    val style: Int,
    val moduleType: Int,
    val gwType: Int,
    val bannerTitle: String = "",
    val bannerSubtitle: String = "",
    val buttonText: String = "",
    val items: List<MineSnapshotItem> = emptyList(),
)

/**
 * What the Mine page showed when the host last built it. [capturedAt] is 0 for the built-in [defaultTemplate], which
 * only stands in until the host publishes a live one.
 */
data class MineSnapshot(
    val topBar: List<MineBlock>,
    val hasVipBanner: Boolean,
    val hasLiveTip: Boolean,
    val groups: List<MineSnapshotGroup>,
    val capturedAt: Long = 0L,
) {
    val isLive: Boolean get() = capturedAt > 0L

    companion object {
        /** Bilibili 9.21.0's Mine page for an ordinary logged-in account. */
        fun defaultTemplate(): MineSnapshot = MineSnapshot(
            topBar = listOf(MineBlock.CAST, MineBlock.SCAN, MineBlock.THEME, MineBlock.DARK_MODE),
            hasVipBanner = true,
            hasLiveTip = false,
            capturedAt = 0L,
            groups = listOf(
                MineSnapshotGroup(
                    title = "", style = 1, moduleType = 0, gwType = 0,
                    items = items(
                        379L to ("离线缓存" to "bilibili://main/drawer/offline"),
                        383L to ("历史记录" to "bilibili://main/drawer/history"),
                        3071L to ("我的收藏" to "bilibili://user_center/favourite?version=2"),
                        2829L to ("稍后再看" to "bilibili://user_center/watch_later_v2"),
                    ),
                ),
                MineSnapshotGroup(
                    title = "创作中心", style = 1, moduleType = 1, gwType = 0,
                    bannerTitle = "发布你的第一个视频",
                    bannerSubtitle = "领限定头像挂件，赢活动奖金",
                    buttonText = "有奖发布",
                ),
                MineSnapshotGroup(
                    title = "我的服务", style = 1, moduleType = 4, gwType = 0,
                    items = items(
                        3910L to ("在用小程序" to "bilibili://smallapp/compose/recentvisit?scene=2"),
                        386L to ("我的课程" to "https://m.bilibili.com/cheese/home"),
                        387L to ("免流量服务" to "bilibili://main/drawer/freedata"),
                        388L to ("个性装扮" to "https://www.bilibili.com/h5/mall/home?navhide=1&f_source=shop&from=myservice"),
                        390L to ("我的钱包" to "bilibili://bilipay/mine_wallet"),
                        389L to ("游戏中心" to "bilibili://game_center/user?sourceFrom=100003"),
                        3606L to ("会员购订单" to "bilibili://mall/abhome?bizType=mine&guideType=order&from=appMine&msource=appMine"),
                        392L to ("我的直播" to "https://live.bilibili.com/p/html/live-app-center/index.html?hybrid_set_header=2&-Abrowser=live&is_live_webview=1"),
                        2908L to ("漫画" to "https://manga.bilibili.com/m/ranking?from=manga_kingcon"),
                        3045L to ("必火推广" to "https://cm.bilibili.com/offline-fly-h5?navhide=1#/fly/home?from=tuijian"),
                        543L to ("创作中心" to "bilibili://main/drawer/upper"),
                        517L to ("社区中心" to "https://www.bilibili.com/blackboard/dynamic/169422"),
                        923L to ("哔哩哔哩公益" to "https://love.bilibili.com/h5?navhide=1"),
                        967L to ("工房" to "https://mall.bilibili.com/neul-next/circle/index.html?page=circle_home&circleName=circle_paint&tabKey=gf_market&msource=mine&noTitleBar=1&outsideMall=yes"),
                        989L to ("能量加油站" to "https://www.bilibili.com/blackboard/era/rXSKAERkF1S7tYvp.html?auto_media_playback=1"),
                    ),
                ),
                MineSnapshotGroup(
                    title = "更多服务", style = 2, moduleType = 0, gwType = 0,
                    items = items(
                        395L to ("联系客服" to "https://www.bilibili.com/h5/customer-service"),
                        811L to ("听视频" to "bilibili://podcast"),
                        963L to ("未成年人守护" to "https://www.bilibili.com/h5/teenagers/home?navhide=1"),
                    ) + listOf(
                        MineSnapshotItem(SettingsPoints.MINE_ENTRY_ID, "BiliEnhancer", SettingsPoints.MINE_ENTRY_URI, protected = true),
                        MineSnapshotItem(10L, "设置", SettingsPoints.MINE_PREFERENCE_URI, protected = true),
                    ),
                ),
            ),
        )

        private fun items(vararg entries: Pair<Long, Pair<String, String>>): List<MineSnapshotItem> =
            entries.map { (id, titleAndUri) -> MineSnapshotItem(id, titleAndUri.first, titleAndUri.second) }
    }
}

/** [MineSnapshot] as JSON text, version 1. A reader skips what it does not know, and a version it does not know is no snapshot. */
object MineSnapshotCodec {
    private const val VERSION = 1

    fun encode(snapshot: MineSnapshot): String =
        JSONObject().apply {
            put("v", VERSION)
            put("at", snapshot.capturedAt)
            put("top", JSONArray(snapshot.topBar.map { it.id }))
            put("vip", snapshot.hasVipBanner)
            put("live", snapshot.hasLiveTip)
            put(
                "groups",
                JSONArray().apply {
                    snapshot.groups.forEach { group ->
                        put(
                            JSONObject().apply {
                                put("title", group.title)
                                put("style", group.style)
                                put("module", group.moduleType)
                                put("gw", group.gwType)
                                put("bt", group.bannerTitle)
                                put("bs", group.bannerSubtitle)
                                put("btn", group.buttonText)
                                put(
                                    "items",
                                    JSONArray().apply {
                                        group.items.forEach { item ->
                                            put(
                                                JSONObject().apply {
                                                    put("id", item.id)
                                                    put("title", item.title)
                                                    put("uri", item.uri)
                                                    put("p", item.protected)
                                                    if (item.icon.isNotEmpty()) put("icon", item.icon)
                                                },
                                            )
                                        }
                                    },
                                )
                            },
                        )
                    }
                },
            )
        }.toString()

    /** Null for text that is not a version 1 snapshot. */
    fun decode(raw: String?): MineSnapshot? {
        if (raw.isNullOrBlank()) return null
        return try {
            val json = JSONObject(raw)
            if (json.optInt("v", -1) != VERSION) return null
            val top = json.optJSONArray("top").objects { array, i -> array.optString(i, "") }
                .mapNotNull { MineBlock.byId(it) }
                .filter { it.group == MineBlockGroup.TOP_BAR }
                .distinct()
            val groups = json.optJSONArray("groups").objects { array, i -> array.optJSONObject(i) }
                .filterNotNull()
                .map(::groupOf)
            MineSnapshot(
                topBar = top,
                hasVipBanner = json.optBoolean("vip", false),
                hasLiveTip = json.optBoolean("live", false),
                groups = groups,
                capturedAt = json.optLong("at", 0L).coerceAtLeast(0L),
            )
        } catch (_: JSONException) {
            null
        }
    }

    private fun groupOf(json: JSONObject): MineSnapshotGroup =
        MineSnapshotGroup(
            title = json.optString("title", ""),
            style = json.optInt("style", 0),
            moduleType = json.optInt("module", 0),
            gwType = json.optInt("gw", 0),
            bannerTitle = json.optString("bt", ""),
            bannerSubtitle = json.optString("bs", ""),
            buttonText = json.optString("btn", ""),
            items = json.optJSONArray("items").objects { array, i -> array.optJSONObject(i) }.filterNotNull().map { item ->
                MineSnapshotItem(
                    id = item.optLong("id", 0L),
                    title = item.optString("title", ""),
                    uri = item.optString("uri", ""),
                    protected = item.optBoolean("p", false) || MineTargets.isProtectedUri(item.optString("uri", "")),
                    icon = item.optString("icon", ""),
                )
            },
        )

    private fun <T> JSONArray?.objects(at: (JSONArray, Int) -> T): List<T> =
        if (this == null) emptyList() else (0 until length()).map { at(this, it) }
}

/** The one-tap "hide the clutter" choice, computed against what the page shows. */
object MinePurifyPreset {
    /** Items that stay under the minimal preset: the library entries and podcast, matched by uri first, then by title. */
    private val essentialUris = listOf(
        "bilibili://main/drawer/offline",
        "bilibili://main/drawer/history",
        "bilibili://main/drawer/favorites",
        "bilibili://user_center/favourite",
        "bilibili://main/drawer/watch-later",
        "bilibili://user_center/watch_later",
        "bilibili://podcast",
    )
    private val essentialTitles = setOf("离线缓存", "历史记录", "我的收藏", "稍后再看", "听视频")

    fun isEssential(item: MineSnapshotItem): Boolean =
        item.protected || MineTargets.isProtectedUri(item.uri) ||
            essentialUris.any { item.uri.startsWith(it) } || item.title in essentialTitles

    fun minimalTokens(snapshot: MineSnapshot): Set<String> {
        val tokens = LinkedHashSet<String>()
        for (block in MineBlock.entries) {
            if (!block.minimalHide) continue
            if (isPresent(snapshot, block)) tokens += block.token
        }
        for (group in snapshot.groups) {
            if (MinePurifier.cardBlockOf(group.moduleType, group.gwType, group.items.isNotEmpty()) != null) continue
            for (item in group.items) {
                val token = item.token ?: continue
                if (!isEssential(item)) tokens += token
            }
        }
        return tokens
    }

    private fun isPresent(snapshot: MineSnapshot, block: MineBlock): Boolean = when (block) {
        MineBlock.VIP_BANNER -> snapshot.hasVipBanner
        MineBlock.LIVE_TIP -> snapshot.hasLiveTip
        MineBlock.CREATOR, MineBlock.COMPOSE, MineBlock.NOTICE ->
            snapshot.groups.any { MinePurifier.cardBlockOf(it.moduleType, it.gwType, it.items.isNotEmpty()) == block }
        else -> block in snapshot.topBar
    }
}

/** How [MinePurifier] reads and edits the host's menu groups, which core cannot name. */
interface MineGroupAdapter<G : Any, I : Any> {
    /** The group's items, or null for a group that holds none (a banner). */
    fun itemsOf(group: G): List<I>?

    fun setItems(group: G, items: List<I>)

    fun uriOf(item: I): String?

    fun idOf(item: I): Long

    fun moduleTypeOf(group: G): Int

    fun gwTypeOf(group: G): Int

    /** Whether [group] is shown as the creator promotion banner rather than an item list. */
    fun isCreatorBanner(group: G): Boolean = moduleTypeOf(group) == MinePurifier.MODULE_CREATOR && itemsOf(group).isNullOrEmpty()
}

class MineFilterResult<G : Any>(val groups: List<G>, val removedGroups: Int, val removedItems: Int) {
    val changed: Boolean get() = removedGroups > 0 || removedItems > 0
}

object MinePurifier {
    internal const val MODULE_CREATOR = 1
    internal const val MODULE_NOTICE = 3
    internal const val GW_COMPOSE = 1

    /**
     * The whole-group card block that controls a group, or null when the group is controlled per item.
     * Recommend and notice groups are always whole cards; creator is a card only when it has no items.
     */
    internal fun cardBlockOf(moduleType: Int, gwType: Int, hasItems: Boolean): MineBlock? = when {
        moduleType == MODULE_CREATOR && !hasItems -> MineBlock.CREATOR
        gwType == GW_COMPOSE -> MineBlock.COMPOSE
        moduleType == MODULE_NOTICE -> MineBlock.NOTICE
        else -> null
    }

    /**
     * Whether [hidden] takes every item of a group at once: the creator block does, as a set saved while the group was a
     * banner, or before its items could be hidden one by one, names no item.
     */
    internal fun hidesAllItems(moduleType: Int, hidden: Set<String>): Boolean =
        moduleType == MODULE_CREATOR && MineBlock.CREATOR.token in hidden

    /**
     * [rawGroups] without the hidden items and cards. The host appends its 设置 row to the last group's list and
     * BiliEnhancer's entry rides in that same group, so that anchor group stays even when every server item in it is
     * hidden, and a protected item is never removed.
     */
    fun <G : Any, I : Any> filterGroups(adapter: MineGroupAdapter<G, I>, rawGroups: List<G>, hidden: Set<String>): MineFilterResult<G> {
        val anchor = anchorOf(adapter, rawGroups)
        val kept = ArrayList<G>(rawGroups.size)
        var removedGroups = 0
        var removedItems = 0
        for (group in rawGroups) {
            val isAnchor = group === anchor
            val items = adapter.itemsOf(group)
            val card = cardBlockOf(adapter, group)
            if (card != null) {
                if (!isAnchor && card.token in hidden) {
                    removedGroups++
                    continue
                }
                if (items != null) adapter.setItems(group, ArrayList(items))
                kept += group
                continue
            }
            if (items == null) {
                kept += group
                continue
            }
            if (items.isEmpty()) {
                adapter.setItems(group, ArrayList())
                kept += group
                continue
            }
            val allHidden = hidesAllItems(adapter.moduleTypeOf(group), hidden)
            val keptItems = items.filterTo(ArrayList(items.size)) { item ->
                MineTargets.isProtectedUri(adapter.uriOf(item)) || !(allHidden || isHidden(adapter, item, hidden))
            }
            if (keptItems.isEmpty() && !isAnchor) {
                removedGroups++
                removedItems += items.size
                continue
            }
            adapter.setItems(group, keptItems)
            if (keptItems.size != items.size) {
                removedItems += items.size - keptItems.size
            }
            kept += group
        }
        return MineFilterResult(kept, removedGroups, removedItems)
    }

    private fun <G : Any, I : Any> cardBlockOf(adapter: MineGroupAdapter<G, I>, group: G): MineBlock? = when {
        adapter.isCreatorBanner(group) -> MineBlock.CREATOR
        adapter.gwTypeOf(group) == GW_COMPOSE -> MineBlock.COMPOSE
        adapter.moduleTypeOf(group) == MODULE_NOTICE -> MineBlock.NOTICE
        else -> null
    }

    private fun <G : Any, I : Any> isHidden(adapter: MineGroupAdapter<G, I>, item: I, hidden: Set<String>): Boolean =
        MineTargets.itemToken(adapter.uriOf(item), adapter.idOf(item))?.let { it in hidden } == true

    /** The group that holds 设置, else the last ordinary group with a list, else the last group with a list. */
    private fun <G : Any, I : Any> anchorOf(adapter: MineGroupAdapter<G, I>, groups: List<G>): G? {
        groups.firstOrNull { group ->
            adapter.itemsOf(group)?.any { adapter.uriOf(it) == SettingsPoints.MINE_PREFERENCE_URI } == true
        }?.let { return it }
        val listed = groups.filter { adapter.itemsOf(it) != null }
        val ordinary = listed.filter {
            adapter.moduleTypeOf(it) != MODULE_CREATOR && adapter.moduleTypeOf(it) != MODULE_NOTICE && adapter.gwTypeOf(it) != GW_COMPOSE
        }
        return ordinary.lastOrNull() ?: listed.lastOrNull()
    }
}

/** Counts what the editor marks on [snapshot], or what is stored while no real page is known. */
fun minePurifySummary(raw: String, snapshot: MineSnapshot?): String {
    val hidden = MineTargets.parse(raw)
    val count = if (snapshot == null || snapshot.capturedAt == 0L) storedCount(hidden) else MineLayout.markedCount(snapshot, hidden)
    return if (count == 0) "未隐藏任何模块" else "已隐藏 $count 项"
}

/**
 * The editor stores 创作中心 next to its items once all of them are hidden, and it is none of them. The template knows
 * the items of every other group.
 */
private fun storedCount(hidden: Set<String>): Int {
    val elsewhere = MineSnapshot.defaultTemplate().groups.flatMap { it.items }.mapNotNullTo(HashSet()) { it.token }
    val hasCreatorItems = hidden.any { !it.startsWith(MineTargets.BLOCK_PREFIX) && it !in elsewhere }
    return if (hasCreatorItems) (hidden - MineBlock.CREATOR.token).size else hidden.size
}

val minePurifySetting = VisualSetting(Features.MINE_PURIFY_HIDDEN, "自定义「我的」页面") { minePurifySummary(it, null) }

internal val minePurify = Feature(
    key = Features.MINE_PURIFY,
    title = "自定义「我的」页面",
    category = Category.MINE,
    alwaysOn = true,
    rules = listOf(
        Rule.Method(SettingsPoints.MINE_SECTIONS_UPDATE) {
            if (MineTargets.parse(minePurifySetting.value).isNotEmpty()) Outcome.Watched else Outcome.Proceed
        },
    ),
    setting = minePurifySetting,
)
