package io.github.bilienhancer.hook

import com.bilibili.base.util.NumberFormat
import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProtoMessage
import io.github.bilienhancer.core.Viewunite
import io.github.bilienhancer.core.expandAbbreviated
import io.github.bilienhancer.core.fullNumber
import io.github.bilienhancer.core.introductionTabs
import io.github.bilienhancer.core.listFixture
import io.github.bilienhancer.core.proto
import kntr.base.localization.g
import kntr.base.localization.h
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val SEARCH_ALL = "bilibili.polymer.app.search.v1.Search/SearchAll"
private const val SEARCH_BY_TYPE = "bilibili.polymer.app.search.v1.Search/SearchByType"
private const val VIEW_SERVICE = Viewunite.SERVICE

class FullNumberTest {
    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.FULL_NUMBER) }
    private val methods = rig.methodPoints()
    private val localizationFormat = g::class.java.getMethod(
        "a",
        h::class.java,
        Long::class.javaPrimitiveType,
        Int::class.javaPrimitiveType,
        Boolean::class.javaPrimitiveType,
    )
    private val legacyFormat = NumberFormat::class.java.getMethod(
        "format",
        Long::class.javaPrimitiveType,
        String::class.java,
    )
    private val rule = h()

    @Before
    fun install() {
        g.reset()
        NumberFormat.reset()
        methods.scanAll()
    }

    private fun callLocalization(value: Long, mode: Int = 0, flag: Boolean = false): String =
        rig.xposed.call(localizationFormat, null, rule, value, mode, flag) as String

    private fun callLegacy(value: Long, fallback: String = "-"): String =
        rig.xposed.call(legacyFormat, null, value, fallback) as String

    private fun pointStatuses() = methods.statuses() + (AdapterKind.MOSS.id to PointStatus.Installed(Locator.NAME))

    private fun status() = rig.router.featureStatuses(pointStatuses()).first { it.key == Features.FULL_NUMBER }.status

    private fun viewFixture(name: String): ByteArray =
        checkNotNull(FullNumberTest::class.java.classLoader?.getResourceAsStream("moss/bilibili.app.viewunite.v1.$name")) {
            "missing fixture $name"
        }.use { it.readBytes() }

    @Test
    fun featureIsOffByDefaultInDisplayCategory() {
        assertSame(fullNumber, Features.byKey(Features.FULL_NUMBER))
        assertEquals(Category.DISPLAY, fullNumber.category)
        assertFalse(fullNumber.defaultOn)
    }

    @Test
    fun localizationFormatExpandsAtOrAbove1000AndAtOrBelowMinus1000IncludingLongMinValue() {
        assertEquals("1000", callLocalization(1000L))
        assertEquals("123456", callLocalization(123_456L))
        assertEquals("-1000", callLocalization(-1000L))
        assertEquals("-12345", callLocalization(-12_345L))
        assertEquals(Long.MIN_VALUE.toString(), callLocalization(Long.MIN_VALUE))
        assertEquals(0, g.calls)
        assertEquals(HookStatus.Active(5), status())
    }

    @Test
    fun localizationFormatProceedsWithinMinus999To999WithNoHit() {
        assertEquals("-999", callLocalization(-999L))
        assertEquals("0", callLocalization(0L))
        assertEquals("999", callLocalization(999L))
        assertEquals(3, g.calls)
        assertEquals(HookStatus.Active(0), status())
        assertTrue(rig.routeLog.isEmpty())
    }

    @Test
    fun legacyNumberFormatExpandsAtOrAbove10000AndProceedsBelow10000() {
        assertEquals("10000", callLegacy(10_000L))
        assertEquals("250000", callLegacy(250_000L))
        assertEquals(0, NumberFormat.calls)
        assertEquals(HookStatus.Active(2), status())

        assertEquals("9999", callLegacy(9_999L))
        assertEquals("-", callLegacy(0L))
        assertEquals("--", callLegacy(-1L, "--"))
        assertEquals(3, NumberFormat.calls)
        assertEquals(HookStatus.Active(2), status())
    }

    @Test
    fun legacyNumberFormatProceedsWithNoHitWhenOnlySmallOrFallbackValuesCalled() {
        assertEquals("9999", callLegacy(9_999L))
        assertEquals("--", callLegacy(-1L, "--"))
        assertEquals(2, NumberFormat.calls)
        assertEquals(HookStatus.Active(0), status())
        assertTrue(rig.routeLog.isEmpty())
    }

    @Test
    fun bothMethodHooksRunNormallyWhenDisabled() {
        rig.disable(Features.FULL_NUMBER)
        assertEquals("12.345K", callLocalization(12_345L))
        assertEquals("-1.0K", callLocalization(-1_000L))
        assertEquals("1.0万", callLegacy(10_000L))
        assertEquals("--", callLegacy(-1L, "--"))
        assertEquals(2, g.calls)
        assertEquals(2, NumberFormat.calls)
        assertEquals(HookStatus.Off, status())
    }

    @Test
    fun missingHostClassesReportUnhookedNamingTheMissingPoints() {
        val locBare = AdapterRig(registry = Features.all).also { it.enable(Features.FULL_NUMBER) }
        val locPoints = locBare.methodPoints()
        locPoints.scanAll(HidingLoader(setOf("kntr.base.localization.g")))
        val locRef = MethodRef("kntr.base.localization.g", "a", listOf("kntr.base.localization.h", "long", "int", "boolean"))
        assertEquals(
            HookStatus.Unhooked(listOf(locRef.id)),
            locBare.router.featureStatuses(locPoints.statuses() + (AdapterKind.MOSS.id to PointStatus.Installed(Locator.NAME)))
                .first { it.key == Features.FULL_NUMBER }.status,
        )

        val legacyBare = AdapterRig(registry = Features.all).also { it.enable(Features.FULL_NUMBER) }
        val legacyPoints = legacyBare.methodPoints()
        legacyPoints.scanAll(HidingLoader(setOf("com.bilibili.base.util.NumberFormat")))
        val legacyRef = MethodRef("com.bilibili.base.util.NumberFormat", "format", listOf("long", "java.lang.String"))
        assertEquals(
            HookStatus.Unhooked(listOf(legacyRef.id)),
            legacyBare.router.featureStatuses(legacyPoints.statuses() + (AdapterKind.MOSS.id to PointStatus.Installed(Locator.NAME)))
                .first { it.key == Features.FULL_NUMBER }.status,
        )
    }

    @Test
    fun expandAbbreviatedHandlesUnitsSuffixesAndEdgeCases() {
        assertEquals("123456", expandAbbreviated("12.3万", 123_456L))
        assertEquals("123456789", expandAbbreviated("1.2亿", 123_456_789L))
        assertEquals("123456", expandAbbreviated("12.3萬", 123_456L))
        assertEquals("123456789", expandAbbreviated("1.2億", 123_456_789L))
        assertEquals("1500", expandAbbreviated("1.5K", 1500L))
        assertEquals("1500", expandAbbreviated("1.5k", 1500L))
        assertEquals("2300000", expandAbbreviated("2.3M", 2_300_000L))
        assertEquals("2300000", expandAbbreviated("2.3m", 2_300_000L))
        assertEquals("1200000000", expandAbbreviated("1.2B", 1_200_000_000L))
        assertEquals("100001", expandAbbreviated("10W+", 100_001L))
        assertEquals("100001", expandAbbreviated("10w+", 100_001L))
        assertEquals("12345播放", expandAbbreviated("1.2万播放", 12_345L))
        assertEquals("56789弹幕", expandAbbreviated("5.6万弹幕", 56_789L))
        assertEquals("1500 views", expandAbbreviated("1.5K views", 1500L))
        assertEquals("32000次观看", expandAbbreviated("3.2 万次观看", 32_000L))

        assertEquals("999", expandAbbreviated("999", 999L))
        assertEquals("05:12", expandAbbreviated("05:12", 312L))
        assertEquals("100MB", expandAbbreviated("100MB", 100L))
        assertEquals("播放 1.2万", expandAbbreviated("播放 1.2万", 12_000L))
        assertEquals("", expandAbbreviated("", 100L))
        assertEquals("12.3万", expandAbbreviated("12.3万", 0L))
        assertEquals("12.3万", expandAbbreviated("12.3万", -1L))
    }

    @Test
    fun viewReplyRewritesArcSeasonAndRelatesWhilePreservingStatInfoWithoutValue() {
        val plain = viewFixture("View_View/plain-1.bin")
        val plainAfter = rig.router.applyMoss("$VIEW_SERVICE/View", plain)
        val plainMsg = ProtoMessage.parse(plainAfter)
        val plainVt = plainMsg.message(Viewunite.ViewReply.ARC)!!
            .message(Viewunite.Arc.STAT)!!
            .message(Viewunite.Stat.VT)!!
        assertEquals("658295", plainVt.string(Viewunite.StatInfo.TEXT))
        assertEquals("658295 views", plainVt.string(Viewunite.StatInfo.PURE_TEXT))
        val plainDm = plainMsg.message(Viewunite.ViewReply.ARC)!!
            .message(Viewunite.Arc.STAT)!!
            .message(Viewunite.Stat.DANMAKU)!!
        assertEquals("583", plainDm.string(Viewunite.StatInfo.TEXT))
        assertEquals("583 danmu", plainDm.string(Viewunite.StatInfo.PURE_TEXT))

        val plainFirstRelateStat = introductionTabs(plainMsg)
            .flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }
            .firstNotNullOf { it.message(Viewunite.Module.RELATES) }
            .messages(Viewunite.Relates.CARDS)
            .first()
            .message(Viewunite.RelateCard.AV)!!
            .message(Viewunite.RelateAvCard.STAT)!!
        assertEquals("10059870", plainFirstRelateStat.message(Viewunite.Stat.VT)!!.string(Viewunite.StatInfo.TEXT))
        assertEquals("6474", plainFirstRelateStat.message(Viewunite.Stat.DANMAKU)!!.string(Viewunite.StatInfo.TEXT))
        assertSame(plainAfter, rig.router.applyMoss("$VIEW_SERVICE/View", plainAfter))

        val adVideo = viewFixture("View_View/ad-video.bin")
        val adAfter = rig.router.applyMoss("$VIEW_SERVICE/View", adVideo)
        val adMsg = ProtoMessage.parse(adAfter)
        val adVt = adMsg.message(Viewunite.ViewReply.ARC)!!
            .message(Viewunite.Arc.STAT)!!
            .message(Viewunite.Stat.VT)!!
        assertEquals("675249", adVt.string(Viewunite.StatInfo.TEXT))
        assertEquals("675249 views", adVt.string(Viewunite.StatInfo.PURE_TEXT))

        val episodes = introductionTabs(adMsg)
            .flatMap { it.messages(Viewunite.IntroductionTab.MODULES) }
            .firstNotNullOf { it.message(Viewunite.Module.UGC_SEASON) }
            .messages(Viewunite.UgcSeasons.SECTION)
            .flatMap { it.messages(Viewunite.UgcSection.EPISODES) }
        assertEquals("675249", episodes[0].message(Viewunite.UgcEpisode.VT)!!.string(Viewunite.StatInfo.TEXT))
        assertEquals("1436755", episodes[1].message(Viewunite.UgcEpisode.VT)!!.string(Viewunite.StatInfo.TEXT))
        assertSame(adAfter, rig.router.applyMoss("$VIEW_SERVICE/View", adAfter))
    }

    @Test
    fun relatesFeedFixtureExpandsPlayCountsAndLeavesDanmakuWithoutValueUntouched() {
        val before = viewFixture("View_RelatesFeed/ad-video-2.bin")
        val after = rig.router.applyMoss("$VIEW_SERVICE/RelatesFeed", before)
        val cards = ProtoMessage.parse(after).messages(Viewunite.RelatesFeedReply.RELATES)

        assertEquals("263334", cards[0].message(Viewunite.RelateCard.AV)!!.message(Viewunite.RelateAvCard.STAT)!!.message(Viewunite.Stat.VT)!!.string(Viewunite.StatInfo.TEXT))
        val card3Danmaku = cards[3].message(Viewunite.RelateCard.AV)!!.message(Viewunite.RelateAvCard.STAT)!!.message(Viewunite.Stat.DANMAKU)!!
        assertNull(card3Danmaku.varint(Viewunite.StatInfo.VALUE))
        assertEquals("35K", card3Danmaku.string(Viewunite.StatInfo.TEXT))
        assertSame(after, rig.router.applyMoss("$VIEW_SERVICE/RelatesFeed", after))
    }

    @Test
    fun searchAllFixtureExpandsAbbreviatedViewCountsAndPreservesSmallOnes() {
        val before = listFixture(SEARCH_ALL, "iphone")
        val after = rig.router.applyMoss(SEARCH_ALL, before)
        val items = ProtoMessage.parse(after).messages(4)

        assertEquals("17348691", items[0].message(37)!!.string(24))
        assertEquals("93281", items[1].message(37)!!.string(24))
        assertEquals("7622", items[2].message(37)!!.string(24))
        assertSame(after, rig.router.applyMoss(SEARCH_ALL, after))
    }

    @Test
    fun playtimeIconsAreNeverRewrittenInViewUniteOrSearch() {
        val viewPlaytime = proto {
            message(Viewunite.ViewReply.ARC) {
                message(Viewunite.Arc.STAT) {
                    message(Viewunite.Stat.VT) {
                        varint(Viewunite.StatInfo.VALUE, 12_345L)
                        string(Viewunite.StatInfo.TEXT, "1.2万")
                        string(Viewunite.StatInfo.PURE_TEXT, "1.2万观看")
                        string(Viewunite.StatInfo.ICON, Viewunite.StatInfo.PLAYTIME_ICON)
                    }
                }
            }
        }
        assertSame(viewPlaytime, rig.router.applyMoss("$VIEW_SERVICE/View", viewPlaytime))

        val searchPlaytime = proto {
            message(4) {
                message(37) {
                    varint(8, 12_345L)
                    string(24, "1.2万")
                    varint(25, 33L)
                }
            }
            message(4) {
                message(54) {
                    varint(5, 67_890L)
                    string(16, "6.7万")
                    varint(17, 33L)
                }
            }
        }
        assertSame(searchPlaytime, rig.router.applyMoss(SEARCH_ALL, searchPlaytime))
    }

    @Test
    fun viewEndPageAndSearchByTypeRewriteAllSupportedCardShapes() {
        fun statInfo(value: Long, text: String) = proto {
            varint(Viewunite.StatInfo.VALUE, value)
            string(Viewunite.StatInfo.TEXT, text)
        }
        val endPage = proto {
            message(Viewunite.ViewEndPageReply.RELATES) {
                message(Viewunite.ViewEndPageCard.RELATE) {
                    message(Viewunite.RelateCard.AV) {
                        message(Viewunite.RelateAvCard.STAT) { message(Viewunite.Stat.VT, statInfo(12_345L, "1.2万")) }
                    }
                }
            }
            message(Viewunite.ViewEndPageReply.RELATES) {
                message(Viewunite.ViewEndPageCard.RELATE) {
                    message(Viewunite.RelateCard.BANGUMI_AV) {
                        message(Viewunite.RelateBangumiAvCard.STAT) { message(Viewunite.Stat.VT, statInfo(23_456L, "2.3万")) }
                    }
                }
            }
            message(Viewunite.ViewEndPageReply.RELATES) {
                message(Viewunite.ViewEndPageCard.RELATE) {
                    message(Viewunite.RelateCard.BANGUMI_UGC) {
                        message(Viewunite.RelateBangumiUgcCard.STAT) { message(Viewunite.Stat.DANMAKU, statInfo(34_567L, "3.4万")) }
                    }
                }
            }
        }
        val endPageAfter = rig.router.applyMoss("$VIEW_SERVICE/ViewEndPage", endPage)
        val endCards = ProtoMessage.parse(endPageAfter).messages(Viewunite.ViewEndPageReply.RELATES)
            .map { it.message(Viewunite.ViewEndPageCard.RELATE)!! }
        assertEquals("12345", endCards[0].message(Viewunite.RelateCard.AV)!!.message(Viewunite.RelateAvCard.STAT)!!.message(Viewunite.Stat.VT)!!.string(Viewunite.StatInfo.TEXT))
        assertEquals("23456", endCards[1].message(Viewunite.RelateCard.BANGUMI_AV)!!.message(Viewunite.RelateBangumiAvCard.STAT)!!.message(Viewunite.Stat.VT)!!.string(Viewunite.StatInfo.TEXT))
        assertEquals("34567", endCards[2].message(Viewunite.RelateCard.BANGUMI_UGC)!!.message(Viewunite.RelateBangumiUgcCard.STAT)!!.message(Viewunite.Stat.DANMAKU)!!.string(Viewunite.StatInfo.TEXT))

        val searchByType = proto {
            message(6) {
                message(54) {
                    varint(5, 88_888L)
                    string(16, "8.8万")
                    varint(17, 1L)
                }
            }
        }
        val searchAfter = rig.router.applyMoss(SEARCH_BY_TYPE, searchByType)
        assertEquals("88888", ProtoMessage.parse(searchAfter).messages(6).single().message(54)!!.string(16))
    }

    @Test
    fun mossRepliesStayUntouchedWhenFeatureIsDisabled() {
        rig.disable(Features.FULL_NUMBER)
        val view = viewFixture("View_View/plain-1.bin")
        val search = listFixture(SEARCH_ALL, "iphone")
        assertSame(view, rig.router.applyMoss("$VIEW_SERVICE/View", view))
        assertSame(search, rig.router.applyMoss(SEARCH_ALL, search))
        assertEquals(HookStatus.Off, status())
    }
}
