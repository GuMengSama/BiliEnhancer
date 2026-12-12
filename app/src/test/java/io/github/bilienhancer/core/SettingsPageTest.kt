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
    private val features = listOf(plain, leveled, named, popup)

    @Test
    fun aSettingRowFollowsItsFeaturesSwitchAndFeaturesKeepTheirOrder() {
        val comments = sections(features).single { it.category == Category.COMMENTS }
        assertEquals(listOf(plain, leveled), comments.features)
        assertEquals(listOf(Row.Toggle(plain), Row.Toggle(leveled), Row.Choice(leveled, level)), comments.rows)
        assertEquals(listOf(Row.Toggle(named), Row.Lines(named, names)), sections(features).first { it.category == Category.PLAYER }.rows)
    }

    @Test
    fun sectionGroupsFollowGroupOrderAndSkipEmptyGroups() {
        val groups = sectionGroups(features)
        assertEquals(listOf(CategoryGroup.GENERAL, CategoryGroup.PAGE), groups.map { it.group })
        assertEquals(listOf(Category.STARTUP), groups[0].sections.map { it.category })
        assertEquals(listOf(Category.PLAYER, Category.COMMENTS), groups[1].sections.map { it.category })

        val pageOnly = sectionGroups(listOf(plain, named))
        assertEquals(listOf(CategoryGroup.PAGE), pageOnly.map { it.group })
        assertEquals(listOf(Category.PLAYER, Category.COMMENTS), pageOnly.single().sections.map { it.category })
    }

    @Test
    fun theRealRegistryHasOneSwitchPerFeatureAndARowPerSetting() {
        val rows = sections(Features.all).flatMap { it.rows }
        assertEquals(Features.all.filterNot { it.alwaysOn }.map { it.key }.sorted(), rows.filterIsInstance<Row.Toggle>().map { it.feature.key }.sorted())
        assertEquals(Features.all.count { it.setting != null }, rows.count { it !is Row.Toggle })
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
}
