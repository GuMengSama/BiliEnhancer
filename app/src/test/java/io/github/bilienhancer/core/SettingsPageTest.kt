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
}
