package io.github.bilienhancer.core

import io.github.bilienhancer.core.SegmentCategory.FILLER
import io.github.bilienhancer.core.SegmentCategory.INTRO
import io.github.bilienhancer.core.SegmentCategory.OUTRO
import io.github.bilienhancer.core.SegmentCategory.POI_HIGHLIGHT
import io.github.bilienhancer.core.SegmentCategory.SELFPROMO
import io.github.bilienhancer.core.SegmentCategory.SPONSOR
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorCategoriesTest {
    private val feature = checkNotNull(Features.byKey(Features.SPONSOR_SKIP))
    private val setting = feature.setting as ModesSetting
    private val config = Config(listOf(feature))

    @After
    fun backToDefaults() {
        config.reload(flags())
    }

    private fun choose(text: String) {
        config.reload(flags(strings = mapOf(setting.key to text)))
    }

    @Test
    fun theFeatureIsTheAirDropAssistantWithModesReportViewsAndAccount() {
        assertEquals("空降助手", feature.title)
        assertEquals("sponsor_categories", setting.key)
        assertEquals(SegmentCategory.entries.map { it.key to it.label }, setting.items.map { it.key to it.label })
        assertEquals(listOf("自动跳过", "手动跳过", "仅标记", "关闭"), setting.modes.map { it.label })
        assertEquals(SegmentCategory.entries.associate { it.key to it.defaultMode.key }, setting.defaults)
        val rows = section(listOf(feature), Category.PLAYER)!!.rows
        assertEquals(
            listOf(
                Row.Toggle(feature),
                Row.Modes(feature, setting),
                Row.Bool(feature, sponsorSkipPromptSetting),
                Row.Bool(feature, sponsorReportViewsSetting),
                Row.Account(feature, sponsorAccountSetting),
            ),
            rows,
        )
        assertTrue(SponsorSkip.showUndo)
        assertTrue("reportViews defaults to true", SponsorSkip.reportViews)
    }

    @Test
    fun everyCategoryStartsOnItsDefaultMode() {
        for (c in SegmentCategory.entries) assertEquals(c.key, c.defaultMode, SponsorSkip.mode(c))
        assertEquals(SegmentMode.SKIP, SponsorSkip.mode(SPONSOR))
        assertEquals(SegmentMode.MANUAL, SponsorSkip.mode(POI_HIGHLIGHT))
        assertEquals(SegmentMode.OFF, SponsorSkip.mode(INTRO))
    }

    @Test
    fun aStoredChoiceChangesTheModeAndTheStamp() {
        val before = SponsorSkip.modesStamp
        choose("intro=skip,sponsor=off,filler=manual")
        assertEquals(SegmentMode.SKIP, SponsorSkip.mode(INTRO))
        assertEquals(SegmentMode.OFF, SponsorSkip.mode(SPONSOR))
        assertEquals(SegmentMode.MANUAL, SponsorSkip.mode(FILLER))
        assertEquals(SegmentMode.MARK, SponsorSkip.mode(SELFPROMO))
        assertNotSame(before, SponsorSkip.modesStamp)
        val after = SponsorSkip.modesStamp
        choose("filler=manual,intro=skip, sponsor=off")
        assertSame("the same choice keeps the stamp", after, SponsorSkip.modesStamp)
    }

    @Test
    fun markedAndManualFollowChosenModes() {
        val all = listOf(Segment(0, 10, SPONSOR), Segment(20, 30, INTRO), Segment(40, 50, SELFPROMO))
        assertEquals(listOf(all[0], all[2]), SponsorSkip.marked(all))
        assertTrue(SponsorSkip.manual(all).isEmpty())
        choose("intro=manual,sponsor=off")
        assertEquals(listOf(all[1], all[2]), SponsorSkip.marked(all))
        assertEquals(listOf(all[1]), SponsorSkip.manual(all))
    }

    @Test
    fun markedHighlightsFollowsPoiHighlightMode() {
        val hs = listOf(Highlight(15_000, "h1"))
        assertEquals(hs, SponsorSkip.markedHighlights(hs))
        choose("poi_highlight=off")
        assertTrue(SponsorSkip.markedHighlights(hs).isEmpty())
    }

    @Test
    fun reportViewsAndPrivateUserIdFollowConfig() {
        config.reload(flags(booleans = mapOf("sponsor_report_views" to false, "sponsor_skip_prompt" to false), strings = mapOf("sponsor_private_user_id" to "abc123")))
        assertFalse(SponsorSkip.reportViews)
        assertFalse(SponsorSkip.showUndo)
        assertEquals("abc123", SponsorSkip.privateUserId)
    }

    @Test
    fun skippableKeepsOnlySkipCategoriesAndJoinsThemAcrossCategoriesUnderTheFirstOnesCategory() {
        val all = listOf(Segment(0, 10, SPONSOR), Segment(10, 20, INTRO), Segment(15, 30, OUTRO), Segment(40, 50, SELFPROMO))
        assertEquals(listOf(all[0]), SponsorSkip.skippable(all))
        choose("intro=skip,outro=skip")
        assertEquals(listOf(Segment(0, 30, SPONSOR)), SponsorSkip.skippable(all))
        choose("intro=skip,outro=skip,sponsor=mark")
        assertEquals(listOf(Segment(10, 30, INTRO)), SponsorSkip.skippable(all))
        choose("sponsor=off,selfpromo=off,interaction=off")
        assertTrue(SponsorSkip.skippable(all).isEmpty())
        assertFalse(SponsorSkip.marked(all).isNotEmpty())
    }

    @Test
    fun shownLabelFollowsTheModeOfItsCategoryAndExclusiveAccessAlwaysShows() {
        assertEquals(null, SponsorSkip.shownLabel(null))
        for (mode in listOf("skip", "manual", "mark")) {
            choose("sponsor=$mode,selfpromo=$mode")
            assertEquals(FullLabel.SPONSOR, SponsorSkip.shownLabel(FullLabel.SPONSOR))
            assertEquals(FullLabel.SELFPROMO, SponsorSkip.shownLabel(FullLabel.SELFPROMO))
        }
        choose("sponsor=off")
        assertEquals(null, SponsorSkip.shownLabel(FullLabel.SPONSOR))
        assertEquals(FullLabel.SELFPROMO, SponsorSkip.shownLabel(FullLabel.SELFPROMO))
        choose("sponsor=off,selfpromo=off")
        assertEquals(null, SponsorSkip.shownLabel(FullLabel.SELFPROMO))
        assertEquals(FullLabel.EXCLUSIVE_ACCESS, SponsorSkip.shownLabel(FullLabel.EXCLUSIVE_ACCESS))
        choose(SegmentCategory.entries.joinToString(",") { "${it.key}=off" })
        assertEquals(FullLabel.EXCLUSIVE_ACCESS, SponsorSkip.shownLabel(FullLabel.EXCLUSIVE_ACCESS))
    }

    @Test
    fun theFullLabelsAreGatedByTheirCategoryAndKeyLookupWorks() {
        assertEquals(listOf("sponsor", "selfpromo", "exclusive_access"), FullLabel.entries.map { it.key })
        assertEquals(listOf(SPONSOR, SELFPROMO, null), FullLabel.entries.map { it.gate })
        for (l in FullLabel.entries) assertEquals(l, FullLabel.of(l.key))
        assertEquals(null, FullLabel.of("intro"))
    }
}
