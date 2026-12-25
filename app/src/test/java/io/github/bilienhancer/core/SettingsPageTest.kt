package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsPageTest {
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

    @Test
    fun aMultiChoiceSettingGetsAMultiChoiceRowATextWriteAndSummary() {
        val home = section(listOf(multipled), Category.HOME)!!
        assertEquals(listOf(Row.Toggle(multipled), Row.MultiChoice(multipled, multi)), home.rows)
        assertEquals(Write.Text("multi", "a,c"), Write.parse(listOf(multipled), "multi", "a,c"))
        assertEquals(Write.Text("multi", ""), Write.parse(listOf(multipled), "multi", ""))
        assertNull(Write.parse(listOf(multipled), "multi", 3))
        assertNull(Write.parse(listOf(multipled), "multi", null))

        assertEquals("未选择", multiChoiceSummary(multi, null))
        assertEquals("未选择", multiChoiceSummary(multi, "unknown"))
        assertEquals("已选 1 项：乙", multiChoiceSummary(multi, "b"))
        assertEquals("已选 3 项：甲、乙、丙", multiChoiceSummary(multi, "c,a,b"))
        assertEquals("已选 4 项：甲、乙、丙…", multiChoiceSummary(multi, "d,c,b,a"))
    }

    @Test
    fun aModesSettingGetsAModesRowATextWriteAndSummary() {
        val home = section(listOf(graded), Category.HOME)!!
        assertEquals(listOf(Row.Toggle(graded), Row.Modes(graded, grades)), home.rows)
        assertEquals(Write.Text("grades", "a=lo,b=hi"), Write.parse(listOf(graded), "grades", "a=lo,b=hi"))
        assertEquals(Write.Text("grades", ""), Write.parse(listOf(graded), "grades", ""))
        assertNull(Write.parse(listOf(graded), "grades", 3))
        assertNull(Write.parse(listOf(graded), "grades", null))
        assertNull(Write.parse(listOf(multipled), "grades", "a=lo"))
    }

    @Test
    fun theModesSummaryGroupsItemsByModeAndLeavesTheOffModeOut() {
        assertEquals("高档：甲 · 中档：乙", modesSummary(grades, null))
        assertEquals("高档：甲 · 中档：乙", modesSummary(grades, "garbage"))
        assertEquals("高档：甲、丙 · 中档：乙", modesSummary(grades, "c=hi"))
        assertEquals("中档：甲、乙、丙", modesSummary(grades, "a=mid,b=mid,c=mid"))
        assertEquals("全部关闭", modesSummary(grades, "a=lo,b=lo,c=lo"))
    }

    @Test
    fun aRowThatStoresNothingHasNoKeyToWriteWhileTheFoldedLinesKeepTheirs() {
        val features = listOf(regionUnlock)
        for (key in listOf("region_check", "region_cdn")) {
            for (value in listOf("a.example.com", true, 1)) assertNull("$key $value", Write.parse(features, key, value))
        }
        assertEquals(Write.Text("region_cdn_hk", "a.example.com"), Write.parse(features, "region_cdn_hk", "A.example.com"))
        assertEquals(Write.Text("region_server_tw", "https://a.example.com"), Write.parse(features, "region_server_tw", "a.example.com"))

        val config = Config(features)
        try {
            config.reload(flags(booleans = mapOf("region_credential" to true), strings = mapOf("region_cdn_hk" to "a.example.com")))
            assertEquals("a.example.com", Region.HK.cdn.value)
            assertEquals(true, regionCredential.value)
        } finally {
            config.reload(flags())
        }
    }

    @Test
    fun cardsFollowTheTopicOrderWhileFeaturesKeepTheirOrderInsideACard() {
        val feed = Feature("feed", "推荐", category = Category.HOME, topic = Topic.HOME_FEED, setting = multi)
        val popup = Feature("popup", "弹窗", category = Category.HOME, topic = Topic.HOME_ENTRY)
        val tab = Feature("tab", "底栏", category = Category.HOME, topic = Topic.HOME_ENTRY)
        assertEquals(
            listOf(
                TopicRows(Topic.HOME_ENTRY, listOf(Row.Toggle(popup), Row.Toggle(tab))),
                TopicRows(Topic.HOME_FEED, listOf(Row.Toggle(feed), Row.MultiChoice(feed, multi))),
            ),
            section(listOf(popup, feed, tab), Category.HOME)!!.cards,
        )
    }

    @Test
    fun aSettingUnderAnotherTopicGetsItsRowThereAndIsStillTheFeaturesOwn() {
        val split = Feature(
            "split", "分开", category = Category.REGION, topic = Topic.REGION_SERVER,
            setting = multi, topicSettings = mapOf(Topic.REGION_CDN to listOf(grades)),
        )
        assertEquals(
            listOf(
                TopicRows(Topic.REGION_SERVER, listOf(Row.Toggle(split), Row.MultiChoice(split, multi))),
                TopicRows(Topic.REGION_CDN, listOf(Row.Modes(split, grades))),
            ),
            section(listOf(split), Category.REGION)!!.cards,
        )
        assertEquals(Write.Text("grades", "a=lo"), Write.parse(listOf(split), "grades", "a=lo"))
    }
}
