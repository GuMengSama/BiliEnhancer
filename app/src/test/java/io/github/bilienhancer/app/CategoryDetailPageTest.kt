package io.github.bilienhancer.app

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HttpReply
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Row
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.presetLabels
import io.github.bilienhancer.core.section
import io.github.bilienhancer.core.sections
import io.github.bilienhancer.net.SponsorHttp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CategoryDetailPageTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val originalApi = SponsorHttp.api

    @Before
    fun setUp() {
        SponsorHttp.api = SponsorApi(transport = { _, _, _, _, _ -> HttpReply(503, "") })
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, PageActivity::class.java))
    }

    @After
    fun tearDown() {
        SponsorHttp.api = originalApi
    }

    @Test
    fun anOpenEditDialogStaysOpenWhenTheScreenRotates() {
        val dialogs = sections(Features.all).flatMap { section -> section.rows.mapNotNull(::dialogOf).map { section.category to it } }
        assertTrue(dialogs.isNotEmpty())
        val lost = dialogs.filterNot { (category, dialog) -> survivesRotation(category, dialog) }
        assertEquals(emptyList<String>(), lost.map { (category, dialog) -> "${category.title} / ${dialog.title}" })
    }

    private fun survivesRotation(category: Category, dialog: Dialog): Boolean {
        RuntimeEnvironment.setQualifiers(PORTRAIT)
        return ActivityScenario.launch<PageActivity>(Intent(app, PageActivity::class.java).putExtra(CATEGORY, category.name)).use { page ->
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(dialog.title))
            val closed = shown(dialog.title)
            compose.onAllNodesWithText(dialog.title).onFirst().performClick()
            dialog.option?.let { compose.onAllNodesWithText(it).onLast().performScrollTo().performClick() }
            // The dialog repeats the title of its row.
            assertEquals("${dialog.title} opens", closed + 1, shown(dialog.title))

            RuntimeEnvironment.setQualifiers(LANDSCAPE)
            page.recreate()
            shown(dialog.title) == closed + 1
        }
    }

    private fun shown(text: String): Int = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    /** An edit dialog: the title of the row that opens it, and the [option] to pick first when the row is a dropdown. */
    private class Dialog(val title: String, val option: String? = null)

    private fun dialogOf(row: Row): Dialog? = when (row) {
        is Row.Lines -> Dialog(row.setting.title)
        is Row.Text -> Dialog(row.setting.title, presetLabels(row.setting).last().takeIf { row.setting.presets.isNotEmpty() })
        is Row.MultiChoice -> Dialog(row.setting.title)
        is Row.Modes -> Dialog(row.setting.title)
        is Row.Account -> Dialog(row.setting.title)
        // The two tests close on rotation on purpose; the rest open no dialog here.
        is Row.ServerCheck, is Row.CdnTest, is Row.Toggle, is Row.Choice, is Row.Bool, is Row.Visual -> null
    }

    /** One category's page with every feature on. */
    class PageActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val section = section(Features.all, Category.valueOf(intent.getStringExtra(CATEGORY)!!))!!
            val link = Link.Connected(FrameworkInfo("test", "1", 1), Features.all.associate { it.key to true })
            setContent {
                MiuixTheme {
                    CategoryDetailPage(
                        section, link, broken = emptySet(), pending = emptySet(), onBack = {},
                        onToggle = { _, _ -> }, onIntSetting = { _, _ -> }, onLinesSetting = { _, _ -> }, onTextSetting = { _, _ -> },
                        onMultiChoiceSetting = { _, _ -> }, onModesSetting = { _, _ -> }, onBoolSetting = { _, _ -> },
                        onAccountSetting = { _, _, _, done -> done(PutResult(true)) }, onOpenMineEditor = {},
                    )
                }
            }
        }
    }

    private companion object {
        const val CATEGORY = "category"
        const val PORTRAIT = "w411dp-h914dp-port"
        const val LANDSCAPE = "w914dp-h411dp-land"
    }
}
