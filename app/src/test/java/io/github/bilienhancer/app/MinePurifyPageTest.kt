package io.github.bilienhancer.app

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.MineBlock
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotGroup
import io.github.bilienhancer.core.MineSnapshotItem
import io.github.bilienhancer.core.SettingsPoints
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
class MinePurifyPageTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun registerActivity() {
        RuntimeEnvironment.setQualifiers("w411dp-h1200dp-port")
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, HostActivity::class.java))
    }

    @Test
    fun reversingTheFadeSavesImmediatelyAndPreviewRemovesOnlyHiddenBlocks() {
        RuntimeEnvironment.setQualifiers("w411dp-h650dp-port")
        HostActivity.saves.clear()
        HostActivity.hidden = ""
        ActivityScenario.launch(HostActivity::class.java).use {
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("成为大会员").performClick()
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithText("成为大会员").performClick()
            compose.mainClock.advanceTimeByFrame()
            assertEquals(listOf(MineBlock.VIP_BANNER.token, ""), HostActivity.saves)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithText("已隐藏").assertDoesNotExist()

            compose.onNodeWithText("成为大会员").performClick()
            compose.onNodeWithText("已隐藏").assertExists()
            val edit = compose.onNodeWithText("编辑视图")
            val initial = edit.fetchSemanticsNode().boundsInRoot.top
            compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { assertTrue(it(0f, 24f)) }
            val top = edit.fetchSemanticsNode().boundsInRoot.top
            assertTrue(top < initial)
            compose.onNodeWithText("预览效果").performClick()
            compose.onNodeWithText("成为大会员").assertDoesNotExist()
            compose.onNodeWithText("直播提醒横幅").assertExists()
            assertEquals(top, edit.fetchSemanticsNode().boundsInRoot.top)
            edit.performClick()
            compose.onNodeWithText("成为大会员").assertExists()
            compose.onNodeWithText("已隐藏").assertExists()
        }
    }

    @Test
    fun previewModeIgnoresTapsOnCanvasAndBulkButtonsAndEditModeStillSaves() {
        HostActivity.saves.clear()
        HostActivity.hidden = MineBlock.SCAN.token
        ActivityScenario.launch(HostActivity::class.java).use {
            compose.onNodeWithText("预览效果").performClick()

            compose.onNodeWithText("一键极简").assertIsNotEnabled().performClick()
            compose.onNodeWithText("全部恢复").assertIsNotEnabled().performClick()
            compose.onNodeWithText("成为大会员").performClick()
            compose.onNodeWithText("直播提醒横幅").performClick()
            compose.onNodeWithText("发布你的第一个视频").performClick()
            compose.onNodeWithText("运营通知卡片").performClick()
            compose.onNodeWithText("离线缓存").performClick()
            compose.onNodeWithText("联系客服").performClick()
            assertTrue("preview mode must not save any tap or bulk action", HostActivity.saves.isEmpty())

            compose.onNodeWithText("编辑视图").performClick()
            compose.onNodeWithText("一键极简").assertIsEnabled()
            compose.onNodeWithText("全部恢复").assertIsEnabled()
            compose.onNodeWithText("成为大会员").performClick()
            compose.onNodeWithText("离线缓存").performClick()
            assertEquals(
                listOf(
                    "${MineBlock.SCAN.token}\n${MineBlock.VIP_BANNER.token}",
                    "${MineBlock.SCAN.token}\n${MineBlock.VIP_BANNER.token}\nitem:bilibili://main/drawer/offline",
                ),
                HostActivity.saves,
            )

            compose.onNodeWithText("全部恢复").performClick()
            assertEquals("", HostActivity.saves.last())
        }
    }

    class HostActivity : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val snapshot = MineSnapshot(
                topBar = listOf(MineBlock.CAST, MineBlock.SCAN),
                hasVipBanner = true,
                hasLiveTip = true,
                capturedAt = 1L,
                groups = listOf(
                    MineSnapshotGroup("创作中心", style = 1, moduleType = 1, gwType = 0),
                    MineSnapshotGroup("通知", style = 1, moduleType = 3, gwType = 0, bannerTitle = "运营通知卡片"),
                    MineSnapshotGroup(
                        "我的服务", style = 1, moduleType = 4, gwType = 0,
                        items = listOf(MineSnapshotItem(379L, "离线缓存", "bilibili://main/drawer/offline")),
                    ),
                    MineSnapshotGroup(
                        "更多服务", style = 2, moduleType = 0, gwType = 0,
                        items = listOf(
                            MineSnapshotItem(395L, "联系客服", "https://www.bilibili.com/h5/customer-service"),
                            MineSnapshotItem(10L, "设置", SettingsPoints.MINE_PREFERENCE_URI, protected = true),
                        ),
                    ),
                ),
            )
            setContent {
                var current by remember { mutableStateOf(hidden) }
                val link = Link.Connected(
                    FrameworkInfo("test", "1", 1),
                    emptyMap(),
                    texts = mapOf(Features.MINE_PURIFY_HIDDEN to current),
                )
                MiuixTheme {
                    MinePurifyPage(
                        link = link,
                        snapshot = snapshot,
                        onBack = {},
                        onSaveHidden = {
                            current = it
                            saves += it
                        },
                    )
                }
            }
        }

        companion object {
            var hidden: String = ""
            val saves = ArrayList<String>()
        }
    }
}
