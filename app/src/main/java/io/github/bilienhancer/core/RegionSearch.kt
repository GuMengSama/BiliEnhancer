package io.github.bilienhancer.core

import java.text.Normalizer
import org.json.JSONObject

private object SearchAllReq {
    const val KEYWORD = 1
    const val PAGINATION = 10

    /** order, tid_list, duration_list, pub_time_begin_s, pub_time_end_s and filter_map, set once the person sorts or filters. */
    val FILTERS = listOf(2, 3, 4, 17, 18, 22)
}

private object SearchAllReply {
    const val ITEMS = 4
    const val DISPLAY = 12
    const val ALIENATION_COUNT = 11
    const val GROUP_RULES = 23
}

private object SearchByTypeReq {
    const val TYPE = 1
    const val KEYWORD = 2
    const val PAGINATION = 7
}

private object SearchByTypeReply {
    const val ITEMS = 6
}

/** `Pagination.next`, empty on the first page. */
private const val NEXT = 2

/** `search.v1.Item`. */
private object ResultItem {
    const val URI = 1
    const val PARAM = 2
    const val GOTO = 3
    const val LINKTYPE = 4
    const val TRACKID = 6
    const val OGV_CARD = 19
    const val BANGUMI_RELATES = 20
    const val FIND_MORE = 21
    const val OGV_CHANNEL = 34
    const val OGV_INLINE = 35
    const val BANGUMI = 38

    /** The 暂无搜索结果 header. The recommendations after it have nothing to do with the keyword. */
    const val HOT_RECOMMEND = 47
    const val OGV_CLUSTER = 65
    const val ALIENATION = 67
    const val GROUP_ID = 75
    const val GROUP_TYPE = 89

    /** Every card about a season or a series. */
    val OFFICIAL = listOf(OGV_CARD, BANGUMI_RELATES, FIND_MORE, OGV_CHANNEL, OGV_INLINE, BANGUMI, OGV_CLUSTER)
}

private const val SEASON_ID = 20

private val REASON_STYLE = JsonKind.Nested(
    listOf(
        JsonField(1, "text"),
        JsonField(2, "text_color"),
        JsonField(3, "text_color_night"),
        JsonField(4, "bg_color"),
        JsonField(5, "bg_color_night"),
        JsonField(6, "border_color"),
        JsonField(7, "border_color_night"),
        JsonField(8, "bg_style", JsonKind.Varint),
    ),
)

private val EPISODE = JsonKind.Nested(
    listOf(
        JsonField(1, "uri", JsonKind.Page),
        JsonField(2, "param"),
        JsonField(3, "index"),
        JsonField(4, "badges", REASON_STYLE),
        JsonField(5, "position", JsonKind.Varint),
    ),
)

private val EPISODE_NEW = JsonKind.Nested(
    listOf(
        JsonField(1, "title"),
        JsonField(2, "uri", JsonKind.Page),
        JsonField(3, "param"),
        JsonField(4, "is_new", JsonKind.Varint),
        JsonField(5, "badges", REASON_STYLE),
        JsonField(6, "type", JsonKind.Varint),
        JsonField(7, "position", JsonKind.Varint),
        JsonField(8, "cover"),
        JsonField(9, "label"),
    ),
)

private val WATCH_BUTTON = JsonKind.Nested(listOf(JsonField(1, "title"), JsonField(2, "link", JsonKind.Page)))

private val FOLLOW_BUTTON = JsonKind.Nested(
    listOf(JsonField(1, "icon"), JsonField(2, "texts", JsonKind.TextMap), JsonField(3, "status_report")),
)

private val CHECK_MORE = JsonKind.Nested(listOf(JsonField(1, "content"), JsonField(2, "uri", JsonKind.Page)))

/** `SearchBangumiCard`, whose field names are the keys of a parse server's search item. */
private val BANGUMI_CARD = listOf(
    JsonField(1, "title"),
    JsonField(2, "cover"),
    JsonField(3, "media_type", JsonKind.Varint),
    JsonField(4, "play_state", JsonKind.Varint),
    JsonField(5, "area"),
    JsonField(6, "style"),
    JsonField(7, "styles"),
    JsonField(8, "cv"),
    JsonField(9, "rating", JsonKind.Real),
    JsonField(10, "vote", JsonKind.Varint),
    JsonField(11, "target"),
    JsonField(12, "staff"),
    JsonField(13, "prompt"),
    JsonField(14, "ptime", JsonKind.Varint),
    JsonField(15, "season_type_name"),
    JsonField(16, "episodes", EPISODE),
    JsonField(17, "is_selection", JsonKind.Varint),
    JsonField(18, "is_atten", JsonKind.Varint),
    JsonField(19, "label"),
    JsonField(SEASON_ID, "season_id", JsonKind.Varint),
    JsonField(21, "out_name"),
    JsonField(22, "out_icon"),
    JsonField(23, "out_url"),
    JsonField(24, "badges", REASON_STYLE),
    JsonField(25, "is_out", JsonKind.Varint),
    JsonField(26, "episodes_new", EPISODE_NEW),
    JsonField(27, "watch_button", WATCH_BUTTON),
    JsonField(28, "selection_style"),
    JsonField(29, "check_more", CHECK_MORE),
    JsonField(30, "follow_button", FOLLOW_BUTTON),
    JsonField(31, "style_label", REASON_STYLE),
    JsonField(32, "badges_v2", REASON_STYLE),
    JsonField(33, "styles_v2"),
)

/** What the Southeast Asia gateway has of the card. No follow button, since Bilibili has no such season to follow. */
private val SOUTHEAST_ASIA_CARD = listOf(
    JsonField(1, "title"),
    JsonField(2, "cover"),
    JsonField(3, "season_type", JsonKind.Varint),
    JsonField(7, "styles"),
    JsonField(SEASON_ID, "season_id", JsonKind.Varint),
    JsonField(33, "styles"),
)

private val ITEM_FIELDS = listOf(
    JsonField(ResultItem.URI, "uri", JsonKind.Page),
    JsonField(ResultItem.PARAM, "param"),
    JsonField(ResultItem.TRACKID, "trackid"),
)

/** Where a region's servers search, what they need besides the common parameters, and what their items hold of a [BANGUMI_CARD]. */
private class Catalogue(val path: String, val params: Map<String, String>, val card: List<JsonField>)

private val CATALOGUES = Region.entries.associateWith { Catalogue("/x/v2/search/type", emptyMap(), BANGUMI_CARD) } +
    (Region.TH to Catalogue("/intl/gateway/v2/app/search/type", mapOf("s_locale" to "zh_SG"), SOUTHEAST_ASIA_CARD))

/** A season a parse server found. [card] is how its region's items are read. */
private class Season(val json: JSONObject, val card: List<JsonField>) {
    val id = json.optLong("season_id")
}

/** The edits that add the parse servers' seasons to the first page of 综合 and of the 番剧 and 影视 tabs. */
internal object RegionSearch {
    private const val TIMEOUT_MS = 4_000L
    private const val BANGUMI_TYPE = 7L
    private val TYPES = setOf(BANGUMI_TYPE, 8L)

    /** 综合 mixes everything, so a region gets only this many places there, and only for titles that match. */
    private const val PER_REGION = 3

    /** Below the official season cards that open the page. */
    fun prepareAll(request: ByteArray): Exchange? {
        val search = ProtoMessage.parse(request)
        if (SearchAllReq.FILTERS.any(search::has)) return null
        val keyword = search.string(SearchAllReq.KEYWORD).orEmpty()
        return prepare(
            request, search.message(SearchAllReq.PAGINATION), keyword, BANGUMI_TYPE, SearchAllReply.ITEMS,
            perRegion = PER_REGION,
            fits = { titleMatches(it.json.optString("title"), keyword) },
        ) { reply, official, found ->
            val group = ownFrame(reply)
            val top = topCards(reply, official)
            official.take(top).bytes() + interleave(found.map { seasons -> seasons.map { item(it, group) } }) + official.drop(top).bytes()
        }
    }

    /** By rank, the official result first. Recommendations that stand in for missing results come last, without their header. */
    fun prepareByType(request: ByteArray): Exchange? {
        val search = ProtoMessage.parse(request)
        val type = search.varint(SearchByTypeReq.TYPE)?.takeIf { it in TYPES } ?: return null
        val keyword = search.string(SearchByTypeReq.KEYWORD).orEmpty()
        return prepare(request, search.message(SearchByTypeReq.PAGINATION), keyword, type, SearchByTypeReply.ITEMS) { _, official, found ->
            val results = results(official)
            val recommended = official.drop(if (results.isEmpty()) 1 else results.size)
            interleave(listOf(results.bytes()) + found.map { seasons -> seasons.map { item(it) } }) + recommended.bytes()
        }
    }

    /**
     * [place] makes the new item list from the official one and at most [perRegion] seasons of each region, all of which
     * [fits] accepts. A season comes once, and not at all when it is an official result. An official recommendation of a
     * season that is added is left out. All other official items keep their bytes and order.
     */
    private fun prepare(
        request: ByteArray,
        pagination: ProtoMessage?,
        keyword: String,
        type: Long,
        items: Int,
        perRegion: Int = Int.MAX_VALUE,
        fits: (Season) -> Boolean = { true },
        place: (reply: ProtoMessage, official: List<ProtoMessage>, found: List<List<Season>>) -> List<ByteArray>,
    ): Exchange? {
        val servers = RegionUnlock.configured()
        val client = RegionUnlock.servers
        if (servers.isEmpty() || client == null || keyword.isBlank() || !pagination?.string(NEXT).isNullOrEmpty()) return null
        val params = mapOf("keyword" to keyword, "type" to type.toString(), "pn" to "1", "ps" to "20", "highlight" to "1")
        val calls = servers.map { (region, server) ->
            val catalogue = CATALOGUES.getValue(region)
            RegionCall(region, server, catalogue.path, params + catalogue.params + RegionUnlock.clientParams(region))
        }
        fun merge(bytes: ByteArray): ByteArray {
            val replies = client.ask(calls, TIMEOUT_MS, all = true)
            val reply = ProtoMessage.parse(bytes)
            val official = reply.messages(items)
            val results = results(official)
            val known = results.flatMapTo(HashSet(), ::seasonIds)
            // Another region may have the same season under a title that fits, so this comes before a season is kept once.
            val found = calls.map { call -> seasons(call.region, replies[call.region]).filter { it.id !in known && fits(it) } }
            val once = interleave(found).distinctBy { it.id }.toSet()
            if (once.isEmpty()) return bytes
            val added = found.map { it.filter(once::contains).take(perRegion) }
            val addedIds = added.flatten().mapTo(HashSet()) { it.id }
            val recommended = official.drop(results.size).filter { seasonIds(it).none(addedIds::contains) }
            val merged = place(reply, results + recommended, added)
            reply.remove(items)
            merged.forEach { reply.addMessage(items, it) }
            return reply.toByteArray()
        }
        return Exchange(request, edit = ::merge)
    }

    /** What Bilibili found, without the recommendations it shows when that is nothing. */
    private fun results(official: List<ProtoMessage>) = official.takeWhile { !it.has(ResultItem.HOT_RECOMMEND) }

    /** A server that finds nothing recommends popular seasons too, under the same header. */
    private fun seasons(region: Region, reply: RegionReply?): List<Season> =
        (reply as? RegionReply.Ok)?.body?.optJSONObject("data")?.optJSONArray("items").objects()
            .takeWhile { it.optString("goto") != "hot_recommend" }
            .map { Season(it, CATALOGUES.getValue(region).card) }
            // A server may put a notice of its own among them, with a link to something else.
            .filter { it.id > 0 && (it.json.opt("uri") as? String)?.contains(PAGE_LINK) == true }

    private fun item(season: Season, group: Long? = null): ByteArray = ProtoMessage.build {
        it.writeJson(season.json, ITEM_FIELDS)
        // The app picks the card's view by this name, and has none for a name it does not know.
        it.setString(ResultItem.GOTO, "bangumi")
        it.setString(ResultItem.LINKTYPE, "media_bangumi")
        it.addMessage(ResultItem.BANGUMI, jsonMessage(season.json, season.card))
        if (group != null) it.setVarint(ResultItem.GROUP_ID, group)
    }

    private fun List<ProtoMessage>.bytes(): List<ByteArray> = map { it.toByteArray() }

    private fun <T : Any> interleave(lists: List<List<T>>): List<T> =
        (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { rank -> lists.mapNotNull { it.getOrNull(rank) } }
}

/** The seasons an official card shows: its own, and those of a series or cluster card. */
private fun seasonIds(item: ProtoMessage): List<Long> {
    val cluster = item.message(ResultItem.OGV_CLUSTER)
    val related = item.message(ResultItem.BANGUMI_RELATES)?.messages(6).orEmpty() + cluster?.message(3)?.messages(5).orEmpty()
    return listOfNotNull(
        item.message(ResultItem.BANGUMI)?.varint(SEASON_ID),
        item.string(ResultItem.URI)?.let { SEASON_LINK.find(it) }?.groupValues?.get(1)?.toLongOrNull(),
    ) + related.mapNotNull { it.varint(30) } + cluster?.message(2)?.let(::seasonIds).orEmpty()
}

/** A link to a season or an episode, of this app or the Southeast Asia one. */
private val PAGE_LINK = Regex("bangumi/play/(?:ss|ep)\\d|(?:bangumi|pgc)/season/(?:ep/)?\\d")

private val SEASON_LINK = Regex("/bangumi/play/ss(\\d+)")

/**
 * How many items open the page before the servers' seasons: the official season cards, and before them a campaign or
 * an IP block, whose cards the page only draws together when they come first.
 */
private fun topCards(reply: ProtoMessage, items: List<ProtoMessage>): Int {
    val campaign = if (items.firstOrNull()?.has(ResultItem.ALIENATION) == true) {
        1 + (reply.message(SearchAllReply.DISPLAY)?.varint(SearchAllReply.ALIENATION_COUNT) ?: 0L).toInt()
    } else {
        0
    }
    val rest = items.drop(campaign)
    return items.size - rest.size +
        rest.takeWhile { it.varint(ResultItem.GROUP_TYPE) == CARD_GROUP_TYPE_IP_TREASURE || ResultItem.OFFICIAL.any(it::has) }.size
}

private const val CARD_GROUP_TYPE_IP_TREASURE = 1L

/** The card group that gives each card a rounded frame of its own, null when the reply has no such rule. */
private fun ownFrame(reply: ProtoMessage): Long? = reply.messages(SearchAllReply.GROUP_RULES)
    .firstOrNull { entry -> entry.message(2)?.let { rule -> rule.varint(1) == 1L && rule.bool(2) != true } == true }
    ?.varint(1)

private val HIGHLIGHT = Regex("<em[^>]*>(.*?)</em>")
private val HIGHLIGHT_GAP = Regex("</em>\\s*<em[^>]*>")
private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

/**
 * True when [title] holds every word of [keyword], or when the server highlighted a stretch of it as long as the whole
 * keyword, which is how it marks the traditional or simplified form of the same words.
 */
private fun titleMatches(title: String, keyword: String): Boolean {
    val words = NOT_WORD.split(fold(keyword)).filter { it.isNotEmpty() }
    if (words.isEmpty()) return false
    val joined = title.replace(HIGHLIGHT_GAP, "")
    val plain = NOT_WORD.replace(fold(joined.replace(HIGHLIGHT, "$1")), "")
    return words.all { it in plain } ||
        HIGHLIGHT.findAll(joined).any { NOT_WORD.replace(fold(it.groupValues[1]), "").length >= words.sumOf(String::length) }
}

private fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase()
