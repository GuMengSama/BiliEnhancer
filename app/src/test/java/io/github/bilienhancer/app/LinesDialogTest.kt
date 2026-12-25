package io.github.bilienhancer.app

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LinesDialogTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun registerActivity() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, HostActivity::class.java))
    }

    @Test
    fun savingAnInvalidRegexKeepsTheDialogOpenWithRefusalAndValidInputSaves() {
        HostActivity.saves.clear()
        ActivityScenario.launch(HostActivity::class.java).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("屏蔽的标题关键词"))
            compose.onNodeWithText("屏蔽的标题关键词").performClick()

            compose.onNode(hasSetTextAction()).performTextInput("/(/")
            compose.onNodeWithText("保存").performClick()

            compose.onNodeWithText("正则表达式无效，未添加").assertIsDisplayed()
            assertEquals("dialog stays open", 2, compose.onAllNodesWithText("屏蔽的标题关键词").fetchSemanticsNodes().size)
            assertTrue("invalid regex is not saved", HostActivity.saves.isEmpty())

            compose.onNode(hasSetTextAction()).performTextClearance()
            compose.onNode(hasSetTextAction()).performTextInput("/ok/")
            compose.onNodeWithText("保存").performClick()

            assertEquals(listOf("feed_filter_keywords" to "/ok/"), HostActivity.saves)
        }
    }

    class HostActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val section = section(Features.all, Category.HOME)!!
            val link = Link.Connected(FrameworkInfo("test", "1", 1), Features.all.associate { it.key to true })
            setContent {
                MiuixTheme {
                    CategoryDetailPage(
                        section, link, broken = emptySet(), pending = emptySet(), onBack = {},
                        onToggle = { _, _ -> }, onIntSetting = { _, _ -> },
                        onLinesSetting = { setting, value -> saves += setting.key to value },
                        onTextSetting = { _, _ -> }, onMultiChoiceSetting = { _, _ -> }, onModesSetting = { _, _ -> },
                        onBoolSetting = { _, _ -> }, onAccountSetting = { _, _, _, _ -> }, onOpenMineEditor = {},
                    )
                }
            }
        }

        companion object {
            val saves = ArrayList<Pair<String, String>>()
        }
    }
}
