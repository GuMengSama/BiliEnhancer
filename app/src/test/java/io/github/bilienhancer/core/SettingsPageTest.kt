package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPageTest {
    private val level = IntSetting("level", "等级", 1..6, 3) { "Lv$it" }
    private val names = LinesSetting("names", "名称", "每行一个", invalid = { it.startsWith("!") })

    private val plain = Feature("plain", "普通", "s", Category.COMMENTS)
    private val leveled = Feature("leveled", "分级", "s", Category.COMMENTS, setting = level)
    private val named = Feature("named", "名称", "s", Category.PLAYER, setting = names)
    private val popup = Feature("popup", "弹窗", "s", Category.STARTUP)
    private val visual = VisualSetting("visual", "画布") { "摘要:$it" }
    private val visualized = Feature("visualized", "画布页", "s", Category.MINE, setting = visual)
    private val multi = MultiChoiceSetting(
        "multi",
        "多选",
        listOf(
            ChoiceOption("a", "甲"),
            ChoiceOption("b", "乙"),
            ChoiceOption("c", "丙"),
            ChoiceOption("d", "丁"),
        ),
    )
    private val multipled = Feature("multipled", "多选项", "s", Category.HOME, setting = multi)
    private val grades = ModesSetting(
        "grades",
        "分级",
        listOf(ChoiceOption("a", "甲"), ChoiceOption("b", "乙"), ChoiceOption("c", "丙")),
        listOf(ChoiceOption("hi", "高档"), ChoiceOption("mid", "中档"), ChoiceOption("lo", "关闭")),
        mapOf("a" to "hi", "b" to "mid", "c" to "lo"),
    )
    private val graded = Feature("graded", "分级项", "s", Category.HOME, setting = grades)
    private val features = listOf(plain, leveled, named, popup)

    @Test
    fun sectionsFollowTheCategoryOrderAndSkipEmptyOnes() {
        assertEquals(listOf("启动与更新", "视频播放", "评论区"), sections(features).map { it.title })
    }

    @Test
    fun aSettingRowFollowsItsFeaturesSwitchAndFeaturesKeepTheirOrder() {
        val comments = sections(features).single { it.title == "评论区" }
        assertEquals(Category.COMMENTS, comments.category)
        assertEquals(listOf(plain, leveled), comments.features)
        assertEquals(listOf(Row.Toggle(plain), Row.Toggle(leveled), Row.Choice(leveled, level)), comments.rows)
        assertEquals(listOf(Row.Toggle(named), Row.Lines(named, names)), sections(features).first { it.category == Category.PLAYER }.rows)
    }

    @Test
    fun aVisualSettingGetsAVisualRowAndATextWrite() {
        val mine = section(features + visualized, Category.MINE)!!
        assertEquals(listOf(Row.Toggle(visualized), Row.Visual(visualized, visual)), mine.rows)
        assertEquals(Write.Text("visual", "block:vip"), Write.parse(features + visualized, "visual", "block:vip"))
        assertEquals(Write.Text("visual", ""), Write.parse(features + visualized, "visual", ""))
        assertNull(Write.parse(features + visualized, "visual", 3))
        assertNull(Write.parse(features + visualized, "visual", null))
        assertEquals("摘要:x", visual.summary("x"))
    }

    @Test
    fun anAlwaysOnFeatureHasNoSwitchRowAndIsLeftOutOfTheSwitchableCount() {
        val fixed = Feature("fixed", "固定", "s", Category.MINE, alwaysOn = true, setting = visual)
        val mine = section(listOf(fixed), Category.MINE)!!
        assertEquals(listOf<Row>(Row.Visual(fixed, visual)), mine.rows)
        assertEquals(emptyList<Feature>(), mine.switchable)
        assertEquals(listOf(fixed), mine.features)
        assertEquals(Category.MINE.summary, inAppCategorySummary(Category.MINE, 0, mine.switchable.size))
    }

    @Test
    fun sectionReturnsASingleCategoryOrNullWhenEmpty() {
        val comments = section(features, Category.COMMENTS)!!
        assertEquals(Category.COMMENTS, comments.category)
        assertEquals(listOf(plain, leveled), comments.features)
        assertEquals(listOf(Row.Toggle(plain), Row.Toggle(leveled), Row.Choice(leveled, level)), comments.rows)
        assertNull(section(features, Category.SEARCH))
    }

    @Test
    fun sectionGroupsFollowGroupOrderAndSkipEmptyGroups() {
        val groups = sectionGroups(features)
        assertEquals(listOf(CategoryGroup.GENERAL, CategoryGroup.PAGE), groups.map { it.group })
        assertEquals(listOf("通用", "按页面"), groups.map { it.title })
        assertEquals(listOf(Category.STARTUP), groups[0].sections.map { it.category })
        assertEquals(listOf(Category.PLAYER, Category.COMMENTS), groups[1].sections.map { it.category })

        val pageOnly = sectionGroups(listOf(plain, named))
        assertEquals(listOf(CategoryGroup.PAGE), pageOnly.map { it.group })
        assertEquals(listOf(Category.PLAYER, Category.COMMENTS), pageOnly.single().sections.map { it.category })
    }

    @Test
    fun categoryByNameResolvesKnownNamesAndRejectsNullOrUnknown() {
        for (category in Category.entries) {
            assertEquals(category, categoryByName(category.name))
        }
        assertNull(categoryByName(null))
        assertNull(categoryByName(""))
        assertNull(categoryByName("ad"))
        assertNull(categoryByName("UNKNOWN"))
    }

    @Test
    fun categorySummaryFormatsConnectedAndDisconnectedCounts() {
        assertEquals("共 5 项", categorySummary(null, 5))
        assertEquals("已开启 0 / 5 项", categorySummary(0, 5))
        assertEquals("已开启 2 / 5 项", categorySummary(2, 5))
        assertEquals("已开启 5 / 5 项", categorySummary(5, 5))
    }

    @Test
    fun sectionSummaryMatchesItsCategoryAndInAppSummaryPrependsEnabledCountWhenNonZero() {
        val comments = section(features, Category.COMMENTS)!!
        assertEquals(Category.COMMENTS.summary, comments.summary)
        assertEquals(Category.PLAYER.summary, inAppCategorySummary(Category.PLAYER, 0, 7))
        assertEquals("已开 3/7 · ${Category.PLAYER.summary}", inAppCategorySummary(Category.PLAYER, 3, 7))
    }

    @Test
    fun theRealRegistryHasOneSwitchPerFeatureAndARowPerSetting() {
        val rows = sections(Features.all).flatMap { it.rows }
        assertEquals(Features.all.filterNot { it.alwaysOn }.map { it.key }.sorted(), rows.filterIsInstance<Row.Toggle>().map { it.feature.key }.sorted())
        assertEquals(Features.all.count { it.setting != null }, rows.count { it !is Row.Toggle })
    }

    @Test
    fun parsesAFlagForAFeatureKey() {
        assertEquals(Write.Flag("plain", true), Write.parse(features, "plain", true))
        assertEquals(Write.Flag("plain", false), Write.parse(features, "plain", false))
    }

    @Test
    fun parsesANumberInsideTheRangeAndTextForALinesSetting() {
        assertEquals(Write.Number("level", 6), Write.parse(features, "level", 6))
        assertEquals(Write.Text("names", "a\n!b"), Write.parse(features, "names", "a\n!b"))
        assertEquals(Write.Text("names", ""), Write.parse(features, "names", ""))
    }

    @Test
    fun parsesTheAppearanceKeysWithoutAnyFeatureOwningThem() {
        assertEquals(Write.Number("settings_style", 1), Write.parse(features, "settings_style", 1))
        assertEquals(Write.Number("status_card", 0), Write.parse(emptyList(), "status_card", 0))
        assertNull(Write.parse(features, "settings_style", 2))
        assertNull(Write.parse(features, "settings_style", -1))
        assertNull(Write.parse(features, "status_card", 2))
        assertNull(Write.parse(features, "status_card", "1"))
        assertNull(Write.parse(features, "status_card", true))
    }

    @Test
    fun refusesAnUnknownKey() {
        assertNull(Write.parse(features, "other", true))
        assertNull(Write.parse(features, "report_request", "nonce"))
        assertNull(Write.parse(features, "locations", ""))
    }

    @Test
    fun refusesAValueOfTheWrongType() {
        assertNull(Write.parse(features, "plain", 1))
        assertNull(Write.parse(features, "plain", "true"))
        assertNull(Write.parse(features, "plain", null))
        assertNull(Write.parse(features, "level", "3"))
        assertNull(Write.parse(features, "level", true))
        assertNull(Write.parse(features, "level", 3L))
        assertNull(Write.parse(features, "names", 3))
        assertNull(Write.parse(features, "names", null))
    }

    @Test
    fun refusesAnIntOutsideTheValues() {
        assertNull(Write.parse(features, "level", 0))
        assertNull(Write.parse(features, "level", 7))
        assertNull(Write.parse(features, "level", Int.MIN_VALUE))
    }

    @Test
    fun linesSummaryCountsEntriesAndNamesInvalidLineNumbers() {
        assertEquals("未设置", linesSummary(names, null))
        assertEquals("未设置", linesSummary(names, "  \n"))
        assertEquals("2 个", linesSummary(names, "a\nb\na"))
        assertEquals("3 个，第 2、4 行正则无效", linesSummary(names, "a\n!x\n\n!y"))
        assertTrue(linesSummary(names, "!x").startsWith("1 个"))
    }

    @Test
    fun aMultiChoiceSettingGetsAMultiChoiceRowATextWriteAndSummary() {
        val home = section(features + multipled, Category.HOME)!!
        assertEquals(listOf(Row.Toggle(multipled), Row.MultiChoice(multipled, multi)), home.rows)
        assertEquals(Write.Text("multi", "a,c"), Write.parse(features + multipled, "multi", "a,c"))
        assertEquals(Write.Text("multi", ""), Write.parse(features + multipled, "multi", ""))
        assertNull(Write.parse(features + multipled, "multi", 3))
        assertNull(Write.parse(features + multipled, "multi", null))

        assertEquals("未选择", multiChoiceSummary(multi, null))
        assertEquals("未选择", multiChoiceSummary(multi, "unknown"))
        assertEquals("已选 1 项：乙", multiChoiceSummary(multi, "b"))
        assertEquals("已选 3 项：甲、乙、丙", multiChoiceSummary(multi, "c,a,b"))
        assertEquals("已选 4 项：甲、乙、丙…", multiChoiceSummary(multi, "d,c,b,a"))
    }

    @Test
    fun aModesSettingGetsAModesRowATextWriteAndSummary() {
        val home = section(features + graded, Category.HOME)!!
        assertEquals(listOf(Row.Toggle(graded), Row.Modes(graded, grades)), home.rows)
        assertEquals(Write.Text("grades", "a=lo,b=hi"), Write.parse(features + graded, "grades", "a=lo,b=hi"))
        assertEquals(Write.Text("grades", ""), Write.parse(features + graded, "grades", ""))
        assertNull(Write.parse(features + graded, "grades", 3))
        assertNull(Write.parse(features + graded, "grades", null))
        assertNull(Write.parse(features, "grades", "a=lo"))
    }

    @Test
    fun theModesSummaryGroupsItemsByModeAndLeavesTheOffModeOut() {
        assertEquals("高档：甲 · 中档：乙", modesSummary(grades, null))
        assertEquals("高档：甲 · 中档：乙", modesSummary(grades, "garbage"))
        assertEquals("高档：甲、丙 · 中档：乙", modesSummary(grades, "c=hi"))
        assertEquals("中档：甲、乙、丙", modesSummary(grades, "a=mid,b=mid,c=mid"))
        assertEquals("全部关闭", modesSummary(grades, "a=lo,b=lo,c=lo"))
    }
}
