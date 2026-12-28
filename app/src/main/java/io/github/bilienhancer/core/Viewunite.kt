package io.github.bilienhancer.core

internal object Viewunite {
    const val SERVICE = "bilibili.app.viewunite.v1.View"

    /** The episodes the 缓存 sheet offers. */
    const val SECTIONS_FOR_CACHE = "bilibili.pgc.gateway.view.v1.View/SeasonSectionsForCache"

    object SectionsReq {
        const val SEASON_ID = 2
    }

    /** Its sections are laid out as [SectionData]. */
    object SectionsReply {
        const val SECTIONS = 1
    }

    object ViewReq {
        const val EXTRA_CONTENT = 9
    }

    object ExtraContentEntry {
        const val KEY = 1
        const val VALUE = 2
    }

    object ViewReply {
        const val VIEW_BASE = 1
        const val ARC = 2
        const val OWNER = 4
        const val TAB = 5
        const val SUPPLEMENT = 6
        const val CM = 7
    }

    object ViewBase {
        const val BIZ_TYPE = 1
    }

    object BizType {
        const val UGC = 1L
        const val PGC = 2L
    }

    object Arc {
        const val AID = 1
        const val CID = 2
        const val DURATION = 3
        const val STAT = 4
        const val BVID = 5
        const val COVER = 8
        const val TITLE = 10
    }

    object Owner {
        const val TITLE = 3
        const val MID = 12
    }

    object Stat {
        const val VT = 1
        const val DANMAKU = 2
    }

    object StatInfo {
        const val VALUE = 1
        const val TEXT = 2
        const val PURE_TEXT = 3
        const val ICON = 4
        const val PLAYTIME_ICON = "playtime-square-line@500"
    }

    object Tab {
        const val TAB_MODULE = 1
    }

    object TabModule {
        const val TAB_TYPE = 1
        const val INTRODUCTION = 2
        const val REPLY = 3
    }

    object TabType {
        const val TAB_INTRODUCTION = 1L
        const val TAB_REPLY = 2L
    }

    object ReplyTab {
        const val TITLE = 2
    }

    object IntroductionTab {
        const val TITLE = 1
        const val MODULES = 2
    }

    object Module {
        const val TYPE = 1
        const val OGV_INTRODUCTION = 2
        const val OGV_TITLE = 6
        const val SECTION_DATA = 12
        const val OGV_SEASONS = 15
        const val UGC_SEASON = 16
        const val RELATES = 22
    }

    object OgvIntroduction {
        const val FOLLOWERS = 1
        const val SCORE = 2
        const val PLAY_DATA = 3
        const val SEASON_TYPE_NAME = 8
        const val AREAS = 9
        const val STYLES = 10
        const val ALIAS = 11
        const val OVERVIEW = 12
    }

    object OgvTitle {
        const val TITLE = 1
    }

    object OgvSeasons {
        const val TITLE = 1
        const val SERIAL_SEASON = 2
    }

    object SerialSeason {
        const val SEASON_ID = 1
        const val TITLE = 2
        const val SEASON_TITLE = 3
        const val COVER = 5
        const val LINK = 9
    }

    object SectionData {
        const val ID = 1
        const val SECTION_ID = 2
        const val TITLE = 3
        const val CAN_ORD_DESC = 4
        const val MORE = 5
        const val EPISODES = 7
        const val MODULE_STYLE = 9
        const val TYPE = 13
    }

    object SectionStyle {
        const val LINE = 1
        const val HIDDEN = 2
    }

    object SectionType {
        const val OTHER = 2L
    }

    object ViewEpisode {
        const val EP_ID = 1
        const val BADGE_INFO = 4
        const val STATUS = 6
        const val COVER = 7
        const val AID = 8
        const val TITLE = 9
        const val LONG_TITLE = 12
        const val CID = 14
        const val FROM = 15
        const val SHARE_URL = 16
        const val DIMENSION = 21
        const val RIGHTS = 22
        const val LINK = 26
        const val EP_INDEX = 31
        const val SECTION_INDEX = 32
        const val SHOW_TITLE = 44
    }

    object BadgeInfo {
        const val TEXT = 1
        const val BG_COLOR = 4
        const val BG_COLOR_NIGHT = 5
    }

    object EpisodeStatus {
        const val FREE = 2L
    }

    object ViewPgcAny {
        const val OGV_DATA = 1
    }

    object OgvData {
        const val SEASON_ID = 2
        const val SEASON_TYPE = 3
        const val SHOW_SEASON_TYPE = 4
        const val RIGHTS = 5
        const val USER_STATUS = 6
        const val STAT = 8
        const val MODE = 9
        const val PUBLISH = 10
        const val NEW_EP = 15
        const val STATUS = 17
        const val COVER = 20
        const val SQUARE_COVER = 21
        const val SHARE_URL = 22
        const val TITLE = 24
        const val HORIZONTAL_COVER = 25
        const val CACHE_AUTH_CONFIG = 29
    }

    object SeasonType {
        const val ANIME = 1L
    }

    object SeasonMode {
        const val MULTIPLE_EPISODES = 2L
    }

    object OgvRights {
        const val ALLOW_DOWNLOAD = 1
        const val CAN_WATCH = 3
        const val ONLY_VIP_DOWNLOAD = 15
    }

    object OgvUserStatus {
        const val PAY = 4
    }

    object OgvStat {
        const val FOLLOWERS = 1
        const val PLAY_DATA = 2
    }

    object Rights {
        const val ALLOW_DOWNLOAD = 1
        const val AREA_LIMIT = 7
    }

    object UgcSeasons {
        const val SECTION = 5
    }

    object UgcSection {
        const val EPISODES = 4
    }

    object UgcEpisode {
        const val VT = 8
        const val DANMAKU = 9
    }

    object ModuleType {
        const val OGV_INTRODUCTION = 1L
        const val OGV_TITLE = 2L
        const val POSITIVE = 13L
        const val SECTION = 14L
        const val ACTIVITY = 18L
        const val OGV_SEASONS = 21L
        const val ACTIVITY_ENTRANCE = 26L
        const val BANNER = 30L
        const val ACTIVITY_STAR_RAIL = 52L
        const val ACTIVITY_IFRAME = 53L
        const val MERCHANDISE = 55L
        const val ACTIVITY_GUIDANCE_BAR = 56L
        const val VIDEO_MENTIONS = 63L
    }

    object Relates {
        const val CARDS = 1
    }

    object RelateCard {
        const val RELATE_CARD_TYPE = 1
        const val AV = 2
        const val RESOURCE = 4
        const val BANGUMI_AV = 8
        const val AI_CARD = 9
        const val CM_STOCK = 11
        const val BASIC_INFO = 12
        const val BANGUMI_UGC = 13
        const val HISTORY_AV = 17
    }

    object RelateAvCard {
        const val DURATION = 1
        const val STAT = 4
        const val DURATION_TEXT = 8
    }

    object RelatedAiCard {
        const val AID = 1
        const val DURATION = 2
        const val STAT = 4
    }

    object RelateHistoryAvCard {
        const val DURATION = 1
    }

    object RelateBangumiResourceCard {
        const val MALL_INFO = 13
    }

    object RelateBangumiAvCard {
        const val STAT = 2
    }

    object RelateBangumiUgcCard {
        const val STAT = 2
    }

    object RelateCardType {
        const val UNKNOWN = 0L
        const val AV = 1L
        const val BANGUMI = 2L
        const val RESOURCE = 3L
        const val GAME = 4L
        const val CM = 5L
        const val LIVE = 6L
        const val AI_RECOMMEND = 7L
        const val BANGUMI_AV = 8L
        const val BANGUMI_UGC = 9L
        const val SPECIAL = 10L
        const val COURSE = 11L
        const val MINI_PROGRAM = 12L
        const val HISTORY = 13L
    }

    object CardBasicInfo {
        const val TITLE = 1
        const val AUTHOR = 11
        const val ID = 12
        const val FROM = 13
        const val TRANSLATED_TITLE = 18
    }

    object RelatesFeedReply {
        const val RELATES = 1
        const val PAGINATION = 2
    }

    object Pagination {
        const val NEXT = 2
    }

    object ViewEndPageReply {
        const val RELATES = 1
        const val HALF = 2
    }

    object ViewEndPageCard {
        const val RELATE = 1
    }

    object AIRelateAsyncReply {
        const val CM = 1
        const val MODULE = 2
    }

    object ProtoAny {
        const val VALUE = 2
    }

    object SourceContentDto {
        const val AD_CONTENT = 9
    }

    object CM {
        const val CM_UNDER_PLAYER = 1
        const val SOURCE_CONTENT = 3
        const val PAD_RELATE_CM = 4
        const val SOURCE_CONTENT_ITEM = 5
        const val CM_HALF_PANEL = 6
        const val OVERSEAS_AD_INFO = 7
    }

    object SourceContentItem {
        const val SOURCE_CONTENT = 1
    }

    object PadRelateCM {
        const val CM = 1
        const val LIVE = 2
    }

    object RelateCM {
        const val SOURCE_CONTENT = 2
    }

    object OverseasAdInfo {
        const val SLOTS = 1
    }

    object AsyncModule {
        const val MODULES = 1
    }

    object ViewProgressReply {
        const val VIDEO_GUIDE = 1
        const val DM = 4
    }

    object VideoGuide {
        const val MATERIAL = 1
        const val RIGHT_MATERIAL = 4
    }

    object DmResource {
        const val ATTENTION = 2
        const val CARDS = 3
    }
}

internal fun introductionTabs(reply: ProtoMessage): List<ProtoMessage> =
    reply.message(Viewunite.ViewReply.TAB)?.messages(Viewunite.Tab.TAB_MODULE).orEmpty()
        .filter { it.varint(Viewunite.TabModule.TAB_TYPE) == Viewunite.TabType.TAB_INTRODUCTION }
        .mapNotNull { it.message(Viewunite.TabModule.INTRODUCTION) }
