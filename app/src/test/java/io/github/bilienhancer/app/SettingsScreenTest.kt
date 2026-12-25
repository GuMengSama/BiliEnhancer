package io.github.bilienhancer.app

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun registerScreen() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ScreenActivity::class.java))
        shownLink = Link.Connected(FrameworkInfo("test", "1", 1), emptyMap())
    }

    @Test
    fun theHomePageOpensTheSettingsWhenBilibiliCannot() {
        ActivityScenario.launch(ScreenActivity::class.java).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("状态异常"))
            // The guide row, not the button that starts Bilibili.
            compose.onAllNodesWithText("打开设置").onFirst().performClick()
            compose.onAllNodesWithText("在这里打开设置").onLast().performClick()
            compose.waitForIdle()
            assertEquals(1, shown("启动与更新"))
        }
    }

    private fun shown(text: String): Int = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    class ScreenActivity : ComponentActivity() {
        private val backup = ConfigBackup(this) {}

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                SettingsScreen(
                    link = shownLink, report = null, rescan = Rescan.Idle, backup = backup,
                    onToggle = { _, _ -> }, onIntSetting = { _, _ -> }, onLinesSetting = { _, _ -> }, onRescan = {}, onSimulateRename = { _, _ -> },
                )
            }
        }
    }

    private companion object {
        var shownLink by mutableStateOf<Link>(Link.Disconnected)
    }
}
