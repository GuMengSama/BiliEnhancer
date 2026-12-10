package io.github.bilienhancer.app

import androidx.compose.runtime.saveable.Saver
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.categoryByName

internal sealed interface Page {
    data object Home : StatusOrigin
    data class Status(val from: StatusOrigin) : Page
    data object Settings : StatusOrigin
    data object MineEditor : Page
    data class CategoryPage(val category: Category) : Page
}

/** The pages the status page opens from, and so where its back goes. */
internal sealed interface StatusOrigin : Page

internal fun AppEntry.rootPage(): Page = when (this) {
    AppEntry.HOME -> Page.Home
    AppEntry.SETTINGS -> Page.Settings
    AppEntry.STATUS -> Page.Status(Page.Home)
    AppEntry.MINE_EDITOR -> Page.MineEditor
}

/** Where back goes from this page in an activity that opened on [root], or null to leave the activity. */
internal fun Page.back(root: Page): Page? =
    if (this == root) {
        null
    } else {
        when (this) {
            Page.Home -> null
            Page.Settings -> Page.Home
            is Page.Status -> from
            is Page.CategoryPage -> Page.Settings
            Page.MineEditor -> Page.CategoryPage(Category.MINE)
        }
    }

/** How far from the home page this one is, so a page slides in from the right when it is deeper than the one it replaces. */
internal val Page.depth: Int
    get() = when (this) {
        Page.Home -> 0
        Page.Settings -> 1
        is Page.Status -> from.depth + 1
        is Page.CategoryPage -> 2
        Page.MineEditor -> 3
    }

internal val PageSaver = Saver<Page, String>(
    save = { page ->
        when (page) {
            Page.Home -> "home"
            is Page.Status -> if (page.from == Page.Settings) "status:settings" else "status:home"
            Page.Settings -> "settings"
            Page.MineEditor -> "mine_editor"
            is Page.CategoryPage -> "category:${page.category.name}"
        }
    },
    restore = { saved ->
        when {
            saved == "status:home" -> Page.Status(Page.Home)
            saved == "status:settings" -> Page.Status(Page.Settings)
            saved == "settings" -> Page.Settings
            saved == "mine_editor" -> Page.MineEditor
            saved.startsWith("category:") ->
                categoryByName(saved.removePrefix("category:"))?.let(Page::CategoryPage) ?: Page.Settings
            else -> Page.Home
        }
    },
)
