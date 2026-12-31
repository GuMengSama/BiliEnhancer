package io.github.bilienhancer.core

import io.github.bilienhancer.core.Playerunite.AnyMessage
import io.github.bilienhancer.core.Viewunite.BadgeInfo
import io.github.bilienhancer.core.Viewunite.BizType
import io.github.bilienhancer.core.Viewunite.EpisodeStatus
import io.github.bilienhancer.core.Viewunite.ExtraContentEntry
import io.github.bilienhancer.core.Viewunite.IntroductionTab
import io.github.bilienhancer.core.Viewunite.Module
import io.github.bilienhancer.core.Viewunite.ModuleType
import io.github.bilienhancer.core.Viewunite.OgvData
import io.github.bilienhancer.core.Viewunite.OgvIntroduction
import io.github.bilienhancer.core.Viewunite.OgvRights
import io.github.bilienhancer.core.Viewunite.OgvSeasons
import io.github.bilienhancer.core.Viewunite.OgvStat
import io.github.bilienhancer.core.Viewunite.OgvTitle
import io.github.bilienhancer.core.Viewunite.ReplyTab
import io.github.bilienhancer.core.Viewunite.Rights
import io.github.bilienhancer.core.Viewunite.SeasonMode
import io.github.bilienhancer.core.Viewunite.SeasonType
import io.github.bilienhancer.core.Viewunite.SectionData
import io.github.bilienhancer.core.Viewunite.SectionStyle
import io.github.bilienhancer.core.Viewunite.SectionType
import io.github.bilienhancer.core.Viewunite.SectionsReply
import io.github.bilienhancer.core.Viewunite.SectionsReq
import io.github.bilienhancer.core.Viewunite.SerialSeason
import io.github.bilienhancer.core.Viewunite.StatInfo
import io.github.bilienhancer.core.Viewunite.Tab
import io.github.bilienhancer.core.Viewunite.TabModule
import io.github.bilienhancer.core.Viewunite.TabType
import io.github.bilienhancer.core.Viewunite.ViewBase
import io.github.bilienhancer.core.Viewunite.ViewEpisode
import io.github.bilienhancer.core.Viewunite.ViewPgcAny
import io.github.bilienhancer.core.Viewunite.ViewReply
import io.github.bilienhancer.core.Viewunite.ViewReq
import org.json.JSONArray
import org.json.JSONObject

private const val PGC_TYPE_URL = "type.googleapis.com/bilibili.app.viewunite.pgcanymodel.ViewPgcAny"
private const val PAGE_URL = "https://www.bilibili.com/bangumi/play"

private val PUBLISH = JsonKind.Nested(
    listOf(
        JsonField(1, "pub_time"),
        JsonField(2, "pub_time_show"),
        JsonField(3, "is_started", JsonKind.Varint),
        JsonField(4, "is_finish", JsonKind.Varint),
        JsonField(5, "weekday", JsonKind.Varint),
        JsonField(6, "release_date_show"),
        JsonField(7, "time_length_show"),
        JsonField(8, "unknow_pub_date", JsonKind.Varint),
        JsonField(9, "update_info_desc"),
    ),
)

private val NEW_EP = JsonKind.Nested(listOf(JsonField(1, "id", JsonKind.Varint), JsonField(2, "title"), JsonField(3, "desc")))

private val SEASON_FIELDS = listOf(
    JsonField(OgvData.SEASON_TYPE, "type", JsonKind.Varint),
    JsonField(OgvData.SHOW_SEASON_TYPE, "show_season_type", JsonKind.Varint),
    JsonField(OgvData.MODE, "mode", JsonKind.Varint),
    JsonField(OgvData.PUBLISH, "publish", PUBLISH),
    JsonField(OgvData.NEW_EP, "new_ep", NEW_EP),
    JsonField(OgvData.COVER, "cover"),
    JsonField(OgvData.SQUARE_COVER, "square_cover"),
    JsonField(OgvData.TITLE, "title"),
    JsonField(OgvData.HORIZONTAL_COVER, "horizon_cover"),
)

private val INTRODUCTION_FIELDS = listOf(
    JsonField(OgvIntroduction.SEASON_TYPE_NAME, "type_name"),
    JsonField(OgvIntroduction.ALIAS, "origin_name"),
    JsonField(OgvIntroduction.OVERVIEW, "evaluate"),
)

private val SECTION_STYLE = JsonKind.Nested(
    listOf(JsonField(SectionStyle.LINE, "line", JsonKind.Varint), JsonField(SectionStyle.HIDDEN, "hidden", JsonKind.Varint)),
)

private val SECTION_FIELDS = listOf(
    JsonField(SectionData.TITLE, "title"),
    JsonField(SectionData.CAN_ORD_DESC, "can_ord_desc", JsonKind.Varint),
    JsonField(SectionData.MORE, "more"),
    JsonField(SectionData.MODULE_STYLE, "module_style", SECTION_STYLE),
)

private val EPISODE_DIMENSION = JsonKind.Nested(
    listOf(JsonField(1, "width", JsonKind.Varint), JsonField(2, "height", JsonKind.Varint), JsonField(3, "rotate", JsonKind.Varint)),
)

private val EPISODE_FIELDS = listOf(
    JsonField(ViewEpisode.COVER, "cover"),
    JsonField(ViewEpisode.TITLE, "title"),
    JsonField(ViewEpisode.LONG_TITLE, "long_title"),
    JsonField(ViewEpisode.DIMENSION, "dimension", EPISODE_DIMENSION),
)

private val SERIAL_SEASON_FIELDS = listOf(
    JsonField(SerialSeason.SEASON_ID, "season_id", JsonKind.Varint),
    JsonField(SerialSeason.TITLE, "quarter_title"),
    JsonField(SerialSeason.SEASON_TITLE, "quarter_title"),
)

/**
 * The page hides the comments of an episode marked `area_limit` without asking for them, and takes no danmaku for it.
 * An episode under a [StandInId] has neither on Bilibili and stays marked.
 */
private fun clearAreaLimits(reply: ProtoMessage) {
    introductionTabs(reply)
        .flatMap { it.messages(IntroductionTab.MODULES) }
        .mapNotNull { it.message(Module.SECTION_DATA) }
        .flatMap { it.messages(SectionData.EPISODES) }
        .filterNot { StandInId.isOne(it.varint(ViewEpisode.AID) ?: 0) }
        .forEach { it.message(ViewEpisode.RIGHTS)?.remove(Rights.AREA_LIMIT) }
}

/** The `View/View` rule that opens the comments of restricted episodes, and the page of a season only Southeast Asia has. */
internal object RegionView {
    private const val MEMBERS_ONLY = 13

    fun prepare(request: ByteArray): Exchange? {
        // What [recover] builds comes to [edit] too. Its episodes are not marked as restricted, though the season is.
        var rebuilt = false
        return Exchange(
            request,
            edit = { bytes -> ProtoMessage.edit(bytes) { listEpisodes(it, rebuilt); clearAreaLimits(it) } },
            recover = { code, _ -> if (code in REGION_REFUSALS) recover(request)?.also { rebuilt = true } else null },
        )
    }

    private fun recover(request: ByteArray): ByteArray? {
        val extra = ProtoMessage.parse(request).messages(ViewReq.EXTRA_CONTENT)
            .associate { it.string(ExtraContentEntry.KEY) to it.string(ExtraContentEntry.VALUE)?.toLongOrNull() }
        val season = RegionSeason.ask(extra["season_id"] ?: 0, extra["ep_id"] ?: 0) ?: return null
        RegionUnlock.restrict(season.id)
        return page(season)
    }

    /** The 缓存 sheet lists episodes through a call of its own, which Bilibili refuses for the same seasons. */
    fun prepareSections(request: ByteArray): Exchange {
        val seasonId = ProtoMessage.parse(request).varint(SectionsReq.SEASON_ID) ?: 0
        return Exchange(
            request,
            edit = { bytes -> bytes.also { RegionUnlock.list(ProtoMessage.parse(it).messages(SectionsReply.SECTIONS).episodes(seasonId)) } },
            recover = { code, _ -> if (code in REGION_REFUSALS) RegionSeason.ask(seasonId, episodeId = 0)?.let(::sections) else null },
        )
    }

    private fun listEpisodes(page: ProtoMessage, rebuilt: Boolean) {
        val supplement = page.message(ViewReply.SUPPLEMENT)?.takeIf { it.string(AnyMessage.TYPE_URL) == PGC_TYPE_URL } ?: return
        val season = supplement.message(AnyMessage.VALUE)?.message(ViewPgcAny.OGV_DATA) ?: return
        val sections = introductionTabs(page).flatMap { it.messages(IntroductionTab.MODULES) }.mapNotNull { it.message(Module.SECTION_DATA) }
        val seasonId = season.varint(OgvData.SEASON_ID) ?: 0
        RegionUnlock.list(sections.episodes(seasonId))
        val episodes = sections.flatMap { it.messages(SectionData.EPISODES) }
        if (rebuilt || episodes.isEmpty()) return
        val (limited, open) = episodes.partition { it.message(ViewEpisode.RIGHTS)?.bool(Rights.AREA_LIMIT) == true }
        RegionUnlock.restrict(seasonId, limited.isNotEmpty() && open.all { it.varint(ViewEpisode.STATUS) == EpisodeStatus.FREE })
    }

    private fun List<ProtoMessage>.episodes(seasonId: Long): List<EpisodeIds> =
        flatMap { it.messages(SectionData.EPISODES) }.mapNotNull {
            val id = it.varint(ViewEpisode.EP_ID) ?: return@mapNotNull null
            val cid = it.varint(ViewEpisode.CID) ?: return@mapNotNull null
            EpisodeIds(id, seasonId, it.varint(ViewEpisode.AID) ?: 0, cid)
        }

    private fun sections(found: RegionSeason): ByteArray = ProtoMessage.build { reply ->
        found.sections.forEachIndexed { index, section -> reply.addMessage(SectionsReply.SECTIONS, section(found, section, index + 1L)) }
    }

    private fun page(found: RegionSeason): ByteArray {
        val season = found.json
        val title = ProtoMessage.build { it.writeJson(season, listOf(JsonField(OgvTitle.TITLE, "title"))) }
        val related = season.optJSONObject("series")?.optJSONArray("seasons").objects().filter { it.optLong("season_id") > 0 }
        return ProtoMessage.build { reply ->
            reply.addMessage(ViewReply.VIEW_BASE, ProtoMessage.build { it.setVarint(ViewBase.BIZ_TYPE, BizType.PGC) })
            reply.addMessage(ViewReply.TAB, ProtoMessage.build { tab ->
                tab.addMessage(Tab.TAB_MODULE, tabModule(TabType.TAB_INTRODUCTION, TabModule.INTRODUCTION) { introduction ->
                    introduction.setString(IntroductionTab.TITLE, "简介")
                    introduction.addModule(ModuleType.OGV_TITLE, Module.OGV_TITLE, title)
                    introduction.addModule(ModuleType.OGV_INTRODUCTION, Module.OGV_INTRODUCTION, introduction(season))
                    if (related.size > 1) introduction.addModule(ModuleType.OGV_SEASONS, Module.OGV_SEASONS, serialSeasons(related))
                    found.sections.forEachIndexed { index, section ->
                        val type = if (section === found.main) ModuleType.POSITIVE else ModuleType.SECTION
                        introduction.addModule(type, Module.SECTION_DATA, section(found, section, index + 1L))
                    }
                })
                tab.addMessage(Tab.TAB_MODULE, tabModule(TabType.TAB_REPLY, TabModule.REPLY) { it.setString(ReplyTab.TITLE, "评论") })
            })
            reply.addMessage(ViewReply.SUPPLEMENT, ProtoMessage.build { any ->
                any.setString(AnyMessage.TYPE_URL, PGC_TYPE_URL)
                any.addMessage(AnyMessage.VALUE, ProtoMessage.build { it.addMessage(ViewPgcAny.OGV_DATA, ogvData(season, found.id)) })
            })
        }
    }

    /** Unlike `optString`, empty for a JSON null. */
    private fun JSONObject.text(key: String): String = opt(key)?.takeIf { it is String || it is Number }?.toString().orEmpty()

    private fun tabModule(type: Long, field: Int, build: (ProtoMessage) -> Unit) = ProtoMessage.build {
        it.setVarint(TabModule.TAB_TYPE, type)
        it.addMessage(field, ProtoMessage.build(build))
    }

    private fun ProtoMessage.addModule(type: Long, field: Int, body: ByteArray) {
        addMessage(IntroductionTab.MODULES, ProtoMessage.build {
            it.setVarint(Module.TYPE, type)
            it.addMessage(field, body)
        })
    }

    /** The follow state in the reply may be that of the server's own account, so it stays out. */
    private fun ogvData(season: JSONObject, seasonId: Long) = ProtoMessage.build { data ->
        data.setVarint(OgvData.SEASON_TYPE, SeasonType.ANIME)
        data.setVarint(OgvData.MODE, SeasonMode.MULTIPLE_EPISODES)
        data.writeJson(season, SEASON_FIELDS)
        data.setVarint(OgvData.SEASON_ID, seasonId)
        data.setVarint(OgvData.STATUS, EpisodeStatus.FREE)
        data.setString(OgvData.SHARE_URL, "$PAGE_URL/ss$seasonId")
        data.addMessage(OgvData.RIGHTS, ProtoMessage.build { it.setVarint(OgvRights.CAN_WATCH, 1) })
        data.addMessage(OgvData.STAT, ProtoMessage.build { it.writeStat(season, OgvStat.FOLLOWERS, OgvStat.PLAY_DATA) })
    }

    private fun introduction(season: JSONObject) = ProtoMessage.build { introduction ->
        introduction.writeJson(season, INTRODUCTION_FIELDS)
        introduction.writeStat(season, OgvIntroduction.FOLLOWERS, OgvIntroduction.PLAY_DATA)
        season.optJSONObject("rating")?.text("score")?.takeIf { it.isNotEmpty() }?.let { introduction.setString(OgvIntroduction.SCORE, "${it}分") }
        introduction.setString(OgvIntroduction.AREAS, season.optJSONArray("areas").names())
        introduction.setString(OgvIntroduction.STYLES, season.optJSONArray("styles").names())
    }

    private fun JSONArray?.names(): String = objects().map { it.text("name") }.filter { it.isNotEmpty() }.joinToString("、")

    private fun ProtoMessage.writeStat(season: JSONObject, followers: Int, playData: Int) {
        val stat = season.optJSONObject("stat") ?: return
        writeJson(stat, listOf(JsonField(followers, "followers")))
        val played = season.optJSONObject("stat_format")?.text("play").orEmpty()
        if (played.isEmpty()) return
        addMessage(playData, ProtoMessage.build {
            it.writeJson(stat, listOf(JsonField(StatInfo.VALUE, "views", JsonKind.Varint)))
            it.setString(StatInfo.TEXT, played.removeSuffix("播放"))
            it.setString(StatInfo.PURE_TEXT, played)
            it.setString(StatInfo.ICON, "playdata-square-line@500")
        })
    }

    private fun serialSeasons(seasons: List<JSONObject>) = ProtoMessage.build { message ->
        message.setString(OgvSeasons.TITLE, "系列")
        for (season in seasons) {
            message.addMessage(OgvSeasons.SERIAL_SEASON, ProtoMessage.build {
                it.writeJson(season, SERIAL_SEASON_FIELDS)
                it.setString(SerialSeason.LINK, "$PAGE_URL/ss${season.optLong("season_id")}")
            })
        }
    }

    /** The page keeps one section per [id] and shows as extras only those with a type. */
    private fun section(season: RegionSeason, section: JSONObject, id: Long) = ProtoMessage.build { data ->
        data.writeJson(section, SECTION_FIELDS)
        data.setVarint(SectionData.ID, id)
        data.setVarint(SectionData.SECTION_ID, id)
        if (section !== season.main) data.setVarint(SectionData.TYPE, SectionType.OTHER)
        RegionSeason.episodesOf(section).forEachIndexed { index, episode ->
            data.addMessage(SectionData.EPISODES, episode(episode, season.idsOf(episode)) {
                it.setVarint(ViewEpisode.EP_INDEX, index + 1L)
                it.setVarint(ViewEpisode.SECTION_INDEX, id)
            })
        }
    }

    /**
     * Comments load by `aid`, danmaku by both ids, and the app asks for no subtitles without both. An episode that lacks
     * one, or shares its `aid`, gets a [StandInId] for both, and `area_limit`, which closes its comments and danmaku input.
     */
    private fun episode(episode: JSONObject, ids: EpisodeIds, place: (ProtoMessage) -> Unit) = ProtoMessage.build { message ->
        message.writeJson(episode, EPISODE_FIELDS)
        message.setVarint(ViewEpisode.EP_ID, ids.id)
        message.setVarint(ViewEpisode.AID, ids.aid)
        message.setVarint(ViewEpisode.CID, ids.cid)
        if (StandInId.isOne(ids.cid)) {
            message.addMessage(ViewEpisode.RIGHTS, ProtoMessage.build { it.setVarint(Rights.AREA_LIMIT, 1) })
        }
        // As [MEMBERS_ONLY] the page would ask for Bilibili's own membership.
        message.setVarint(ViewEpisode.STATUS, EpisodeStatus.FREE)
        if (episode.optInt("status") == MEMBERS_ONLY) {
            message.addMessage(ViewEpisode.BADGE_INFO, ProtoMessage.build {
                it.setString(BadgeInfo.TEXT, "东南亚会员")
                it.setString(BadgeInfo.BG_COLOR, "#FB7299")
                it.setString(BadgeInfo.BG_COLOR_NIGHT, "#BB5B76")
            })
        }
        message.setString(ViewEpisode.FROM, "bangumi")
        message.setString(ViewEpisode.LINK, "$PAGE_URL/ep${ids.id}")
        message.setString(ViewEpisode.SHARE_URL, "$PAGE_URL/ep${ids.id}")
        val titles = listOf(episode.text("title_display").ifEmpty { episode.text("title") }, episode.text("long_title"))
        message.setString(ViewEpisode.SHOW_TITLE, titles.filter { it.isNotEmpty() }.distinct().joinToString(" "))
        place(message)
    }
}
