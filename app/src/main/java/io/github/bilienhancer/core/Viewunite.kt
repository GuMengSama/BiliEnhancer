package io.github.bilienhancer.core

internal object Viewunite {
    const val SERVICE = "bilibili.app.viewunite.v1.View"

    object ViewReply {
        const val ARC = 2
        const val OWNER = 4
        const val TAB = 5
        const val CM = 7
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
    }

    object TabType {
        const val TAB_INTRODUCTION = 1L
    }

    object IntroductionTab {
        const val MODULES = 2
    }

    object Module {
        const val TYPE = 1
        const val UGC_SEASON = 16
        const val RELATES = 22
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
        const val ACTIVITY = 18L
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
        const val BANGUMI_AV = 8
        const val CM_STOCK = 11
        const val BASIC_INFO = 12
        const val BANGUMI_UGC = 13
    }

    object RelateAvCard {
        const val STAT = 4
    }

    object RelateBangumiAvCard {
        const val STAT = 2
    }

    object RelateBangumiUgcCard {
        const val STAT = 2
    }

    object RelateCardType {
        const val AV = 1L
        const val GAME = 4L
        const val CM = 5L
        const val LIVE = 6L
        const val SPECIAL = 10L
        const val COURSE = 11L
        const val MINI_PROGRAM = 12L
    }

    object CardBasicInfo {
        const val FROM = 13
    }

    object RelatesFeedReply {
        const val RELATES = 1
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
