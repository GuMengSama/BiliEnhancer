package io.github.bilipure.app

import io.github.bilipure.core.AdapterKind
import io.github.bilipure.core.Category
import io.github.bilipure.core.Features
import io.github.bilipure.core.PointReport
import io.github.bilipure.core.PointStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class PointGroupsTest {
    private val moss = AdapterKind.MOSS.id
    private val rest = AdapterKind.REST.id
    private val settingsEntry = "a.SettingsFragment.onCreatePreferences(android.os.Bundle,java.lang.String)"

    private fun pointsOf(key: String) = Features.byKey(key)!!.rules.map { it.point }.distinct()

    private fun reports(ids: List<String>) = ids.map { PointReport(it, PointStatus.Installed, 0) }

    @Test
    fun noPointsMakeNoGroups() {
        assertEquals(emptyList<PointGroup>(), groupPoints(emptyList()))
    }

    @Test
    fun aPointFallsIntoTheCategoryOfTheFeatureThatUsesIt() {
        val groups = groupPoints(reports(pointsOf(Features.SPLASH_AD) + pointsOf(Features.TEEN_POPUP) + pointsOf(Features.UPDATE_CHECK)))
        assertEquals(listOf(Category.AD, Category.POPUP, Category.MISC), groups.map { it.category })
        assertEquals(pointsOf(Features.SPLASH_AD), groups[0].points.map { it.id })
        assertEquals(pointsOf(Features.TEEN_POPUP), groups[1].points.map { it.id })
        assertEquals(pointsOf(Features.UPDATE_CHECK), groups[2].points.map { it.id })
    }

    @Test
    fun groupsFollowTheCategoryOrderWhateverOrderTheReportListsThePoints() {
        val ids = pointsOf(Features.UPDATE_CHECK) + pointsOf(Features.TEEN_POPUP) + pointsOf(Features.SPLASH_AD)
        assertEquals(listOf(Category.AD, Category.POPUP, Category.MISC), groupPoints(reports(ids)).map { it.category })
    }

    @Test
    fun pointsNoFeatureUsesMakeTheLastGroupWithoutACategory() {
        val groups = groupPoints(reports(listOf(moss, "kotlinx", settingsEntry, rest)))
        assertEquals(listOf(Category.AD, null), groups.map { it.category })
        assertEquals(listOf(moss, settingsEntry, rest), groups[1].points.map { it.id })
    }

    @Test
    fun pointsKeepTheReportOrderInsideAGroup() {
        val ids = pointsOf(Features.SPLASH_AD).reversed()
        assertEquals(ids, groupPoints(reports(ids)).single().points.map { it.id })
    }
}
