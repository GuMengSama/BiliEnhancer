package io.github.bilienhancer.app

import androidx.compose.runtime.saveable.SaverScope
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTest {
    private val mine = Page.CategoryPage(Category.MINE)
    private val homeStatus = Page.Status(Page.Home)
    private val settingsStatus = Page.Status(Page.Settings)
    private val everyPage = listOf(Page.Home, homeStatus, settingsStatus, Page.Settings, Page.MineEditor, mine, Page.CategoryPage(Category.HOME))

    @Test
    fun eachEntryOpensItsOwnPage() {
        assertEquals(Page.Home, AppEntry.HOME.rootPage())
        assertEquals(Page.Settings, AppEntry.SETTINGS.rootPage())
        assertEquals(homeStatus, AppEntry.STATUS.rootPage())
        assertEquals(Page.MineEditor, AppEntry.MINE_EDITOR.rootPage())
    }

    @Test
    fun backFromTheRootLeavesTheActivityWhateverTheRootIs() {
        for (entry in AppEntry.entries) assertNull(entry.rootPage().back(entry.rootPage()))
    }

    @Test
    fun fromTheLauncherSettingsAndStatusFromHomeGoBackToHome() {
        val root = Page.Home
        assertEquals(Page.Home, Page.Settings.back(root))
        assertEquals(Page.Home, homeStatus.back(root))
        assertEquals(Page.Settings, mine.back(root))
        assertEquals(mine, Page.MineEditor.back(root))
    }

    @Test
    fun fromTheHostSettingsIsWhereBackLeaves() {
        val root = Page.Settings
        assertEquals(Page.Settings, Page.CategoryPage(Category.HOME).back(root))
        assertNull(Page.Settings.back(root))
    }

    @Test
    fun backFromTheStatusPageGoesToThePageItWasOpenedFrom() {
        for (root in listOf(Page.Home, Page.Settings)) {
            assertEquals(Page.Settings, settingsStatus.back(root))
            assertEquals(Page.Home, homeStatus.back(root))
        }
    }

    @Test
    fun theStatusPageOpenedDirectlyLeavesOnBack() {
        val root = AppEntry.STATUS.rootPage()
        assertNull(root.back(root))
    }

    @Test
    fun theMineEditorOpenedDirectlyLeavesOnBack() {
        assertNull(Page.MineEditor.back(Page.MineEditor))
    }

    @Test
    fun backFromAnyPageLeavesInAFewStepsWhateverTheRoot() {
        for (entry in AppEntry.entries) for (start in everyPage) {
            var page: Page? = start
            var steps = 0
            while (page != null && steps <= 4) {
                page = page.back(entry.rootPage())
                steps++
            }
            assertNull("$start from $entry never leaves", page)
        }
    }

    @Test
    fun aDeeperPageSlidesInFromTheRight() {
        assertTrue(Page.Settings.depth > Page.Home.depth)
        assertTrue(homeStatus.depth > Page.Home.depth)
        assertTrue(settingsStatus.depth > Page.Settings.depth)
        assertTrue(mine.depth > Page.Settings.depth)
        assertTrue(Page.MineEditor.depth > mine.depth)
    }

    @Test
    fun aPageSurvivesBeingSavedAndRestored() {
        val scope = SaverScope { true }
        for (page in everyPage) {
            val saved = with(PageSaver) { scope.save(page) }
            assertNotNull(saved)
            assertEquals(page, PageSaver.restore(saved!!))
        }
    }

    @Test
    fun aSavedPageThatNoLongerExistsRestoresToTheNearestOne() {
        assertEquals(Page.Settings, PageSaver.restore("category:GONE"))
        assertEquals(Page.Home, PageSaver.restore("main"))
        assertEquals(Page.Home, PageSaver.restore(""))
    }
}
