package io.github.bilienhancer.core

internal val regionDefault = IntSetting(
    "region_default", "默认解析地区", 0..Region.entries.size, 0,
    needs = { Region.entries.getOrNull(it - 1)?.server },
) { choice ->
    if (choice == 0) "不指定" else Region.entries[choice - 1].label
}

internal val regionCredential = BoolSetting(
    "region_credential",
    "向解析服务器提供账号密钥",
    "随搜索、详情、播放和字幕请求发送；密钥可操作你的账号，只提供给信得过的服务器",
)

internal val regionCdnAuto = BoolSetting("region_cdn_auto", "自动选择最快的 CDN", "用于不指定的地区；播放时测速，每次约 3 MB 流量")

/** The codes Bilibili refuses a season or an episode of another region with: that it does not exist, or that the region is wrong. */
internal val REGION_REFUSALS = setOf(-404, -10403)

/** An episode that a parse server played. [current] until Bilibili plays it itself. */
data class Unlocked(val region: Region, val episodeId: Long, val seasonId: Long, val current: Boolean = true)

/**
 * The `aid` and `cid` of an episode whose server gives no usable pair. They are far above those of any video, so what the app asks
 * Bilibili for by them, comments and danmaku included, finds nothing. By an episode id it would find some other video's.
 */
internal object StandInId {
    private const val BASE = 1L shl 50

    fun of(episodeId: Long): Long = BASE + episodeId

    fun isOne(id: Long): Boolean = id > BASE

    fun episodeOf(id: Long): Long? = if (isOne(id)) id - BASE else null
}

object RegionUnlock {
    private const val REMEMBERED = 200
    private const val OVERSEAS_BUILD = "1080003"

    /** Set by the host runtime before the hooks install. Without it no parse server is asked. */
    @Volatile var servers: RegionServers? = null

    /** The host's versionCode, which parse servers get as `build` with its `mobi_app`. */
    @Volatile var build: Long? = null

    /** By cid, which every later call about an episode carries. The newest [REMEMBERED]. */
    private val played = object : LinkedHashMap<Long, Unlocked>() {
        override fun removeEldestEntry(eldest: Map.Entry<Long, Unlocked>) = size > REMEMBERED
    }

    fun remember(cid: Long, unlocked: Unlocked) {
        synchronized(played) {
            played.remove(cid)
            played[cid] = unlocked
        }
    }

    /** Notes that Bilibili now plays [cid] itself. Its region is still the first to ask, should Bilibili refuse it again. */
    fun playedByBilibili(cid: Long) {
        synchronized(played) { played[cid]?.let { played[cid] = it.copy(current = false) } }
    }

    /** Which region plays [cid], null for a video that needs no parse server. */
    fun unlocked(cid: Long): Unlocked? = synchronized(played) { played[cid] }?.takeIf { it.current }

    /** The region to ask first for [episodeId]: the one that played it, else one that played its season, else the person's default. */
    fun firstFor(episodeId: Long, seasonId: Long): Region? {
        val known = synchronized(played) {
            played.values.run { lastOrNull { it.episodeId == episodeId } ?: lastOrNull { seasonId > 0 && it.seasonId == seasonId } }
        }
        return known?.region ?: Region.entries.getOrNull(regionDefault.value - 1)
    }

    internal fun forget() = synchronized(played) { played.clear() }

    /** The regions with a server address, in [Region] order. */
    fun configured(): Map<Region, String> = Region.entries.filter { it.server.value.isNotEmpty() }.associateWith { it.server.value }

    /** The app a request to [region] says it comes from, which also picks the key it is signed with. Southeast Asia has an app of its own. */
    fun clientParams(region: Region): Map<String, String> = mapOf("platform" to "android") +
        if (region == Region.TH) mapOf("mobi_app" to "bstar_a", "build" to OVERSEAS_BUILD)
        else mapOf("mobi_app" to "android") + build?.let { mapOf("build" to it.toString()) }.orEmpty()
}

internal val regionUnlock = Feature(
    key = Features.REGION_UNLOCK,
    title = "番剧地区解锁",
    summary = "需填写解析服务器",
    category = Category.REGION,
    defaultOn = false,
    extraSettings = Region.entries.map { it.server } + ServerCheckItem("region_check", "测试连接") + regionDefault + regionCredential +
        Region.entries.map { it.cdn } + regionCdnAuto + CdnTestItem("region_cdn_test", "番剧 CDN 测速", "每次最多用 22 MB 流量"),
    rules = listOf(
        Rule.Moss("${Viewunite.SERVICE}/View", prepare = RegionView::prepare) { it },
        Rule.Moss("${Playerunite.SERVICE}/PlayViewUnite", prepare = RegionPlay::prepare) { it },
        Rule.Moss("${Playerunite.SERVICE}/PlayHalfChannels", prepare = RegionLimits::prepareHalfChannels) { it },
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchByType", prepare = RegionSearch::prepareByType) { it },
        Rule.Moss("bilibili.polymer.app.search.v1.Search/SearchAll", prepare = RegionSearch::prepareAll) { it },
        Rule.Moss("bilibili.subtitle.Subtitle/SubtitleView", prepare = RegionSubtitle::prepare) { it },
    ),
)
