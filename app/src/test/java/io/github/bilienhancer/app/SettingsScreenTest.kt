package io.github.bilienhancer.app

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.StatusCardStyle
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.Thrown
import io.github.bilienhancer.core.restartStamps
import java.util.Calendar
import java.util.GregorianCalendar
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
        shownLink = linkTo()
        shownReport = null
        shownExporting = false
        exports = 0
        restarts = 0
        rescans = 0
        shownRescan = Rescan.Idle
        shownEntry = AppEntry.HOME
        shownEntrySeq = 0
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

    @Test
    fun aChangedSettingWaitsForARestartAcrossPagesUntilBilibiliStartedWithIt() {
        shownEntry = AppEntry.SETTINGS
        val bar = mapOf(Features.HIDE_BOTTOM_BAR to true)
        val before = linkTo(bar, mapOf("hide_bottom_tabs" to "home"))
        shownLink = before
        shownReport = reportOf(startedWith = restartStamps(Features.all, before.flags()))
        val hint = "1 项改动需重启哔哩哔哩生效"
        val after = linkTo(bar, mapOf("hide_bottom_tabs" to "publish"))
        ActivityScenario.launch(ScreenActivity::class.java).use {
            assertEquals(0, shown(hint))
            shownLink = after
            assertEquals(1, shown(hint))
            compose.onNodeWithText("重启").performClick()
            assertEquals(1, restarts)
        }
        ActivityScenario.launch(ScreenActivity::class.java).use {
            assertEquals("a page opened later still knows", 1, shown(hint))
            shownReport = reportOf(startedWith = restartStamps(Features.all, after.flags()))
            assertEquals("Bilibili started with it", 0, shown(hint))
        }
    }

    @Test
    fun theRestartHintKeepsItsNumberWhileItLeaves() {
        shownEntry = AppEntry.SETTINGS
        val before = linkTo()
        shownLink = before
        shownReport = reportOf(startedWith = restartStamps(Features.all, before.flags()))
        ActivityScenario.launch(ScreenActivity::class.java).use {
            shownLink = linkTo(mapOf(Features.HIDE_BOTTOM_BAR to true))
            assertEquals(1, shown("1 项改动需重启哔哩哔哩生效"))
            compose.mainClock.autoAdvance = false
            shownLink = before
            compose.mainClock.advanceTimeBy(100)
            assertEquals(1, shown("1 项改动需重启哔哩哔哩生效"))
            compose.mainClock.autoAdvance = true
            assertEquals(0, shown("1 项改动需重启哔哩哔哩生效"))
        }
    }

    @Test
    fun anOldReportIsNotCalledWorkingOnceBilibiliDoesNotAnswer() {
        shownReport = reportOf()
        ActivityScenario.launch(ScreenActivity::class.java).use {
            assertEquals(1, shown("工作中"))
            shownRescan = Rescan.NoAnswer("n")
            assertEquals(0, shown("工作中"))
            assertEquals(1, shown("上次正常"))
        }
    }

    @Test
    fun aFaultInAnotherProcessIsOnTheStatusPage() {
        val fault = ProcessFaults("tv.danmaku.bili:web", emptyList(), listOf(FeatureReport(Features.REWARD_AD, HookStatus.Failed("IllegalStateException: boom"))))
        val report = StoredReport(
            Diagnostics("tv.danmaku.bili", null, null, "remote", null, emptyList(), listOf(FeatureReport(Features.REWARD_AD, HookStatus.Active(0))), elsewhere = listOf(fault)),
            System.currentTimeMillis(),
        )
        shownReport = StoredReport.decode(report.encode())
        shownEntry = AppEntry.STATUS
        ActivityScenario.launch(ScreenActivity::class.java).use {
            assertEquals(1, shown("工作异常"))
            assertEquals(1, shown(":web 进程：运行出错已停用，重启哔哩哔哩后重试"))
        }
    }

    /** What Bilibili reports with every switch off, as in issue 1. */
    private fun allOff() = Features.all.map { FeatureReport(it.key, if (it.alwaysOn) HookStatus.Active(0) else HookStatus.Off) }

    @Test
    fun aStartThatFailedIsOnTheHomePage() {
        val thrown = Thrown("start", "IllegalStateException: boom", listOf("at y1.a(BiliEnhancerHost:12)"), 10)
        shownReport = StoredReport(Diagnostics("tv.danmaku.bili", null, "/data/app/x/base.apk", "unknown", null, emptyList(), emptyList(), started = 9, thrown = listOf(thrown)), 11)
        shownLink = Link.Connected(FrameworkInfo("test", "1", 1), emptyMap(), values = mapOf(Appearance.STATUS_CARD.key to StatusCardStyle.BENTO.ordinal))
        ActivityScenario.launch(ScreenActivity::class.java).use {
            assertEquals(1, shown("启动出错"))
            assertEquals("no counts were reported, which is not zero", 1, shown("暂无数据"))
        }
    }

    @Test
    fun theStatusPageExportsTheLogNextToTheRescanEvenWithoutAReportOrAFramework() {
        shownLink = Link.Disconnected
        ActivityScenario.launch(ScreenActivity::class.java).use {
            compose.onAllNodesWithText("运行状态").onFirst().performClick()
            compose.waitForIdle()
            compose.onNodeWithText("导出日志").performClick()
            compose.onNodeWithText("重新扫描").performClick()
            compose.waitForIdle()
            assertEquals("nobody to ask for a scan", 1 to 0, exports to rescans)
            shownLink = linkTo()
            shownExporting = true
            compose.waitForIdle()
            compose.onNodeWithText("导出日志").performClick()
            compose.onNodeWithText("重新扫描").performClick()
            compose.waitForIdle()
            assertEquals("once is enough", 1 to 1, exports to rescans)
        }
    }

    @Test
    fun aReportFromAnotherDaySaysWhichDay() {
        fun at(day: Int, hour: Int) = GregorianCalendar(2026, Calendar.DECEMBER, day, hour, 5, 9).timeInMillis
        assertEquals("更新于 08:05:09", DiagnosticsText.updated(app, at(25, 8), now = at(25, 23)))
        assertEquals("更新于 2026-12-24 23:05", DiagnosticsText.updated(app, at(24, 23), now = at(25, 0)))
    }

    @Test
    fun aBackGestureShowsThePageBehindAndLeavesOnlyOnceItIsFinished() {
        shownEntry = AppEntry.SETTINGS
        ActivityScenario.launch(ScreenActivity::class.java).use { screen ->
            compose.onAllNodesWithText("启动与更新").onFirst().performClick()
            compose.waitForIdle()
            assertEquals(0, shown("隐私保护"))

            pull(screen, 0.4f)
            assertEquals(1, shown("隐私保护"))
            screen.onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }
            compose.waitForIdle()
            assertEquals(0, shown("隐私保护"))

            pull(screen, 0.4f)
            screen.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            assertEquals(1, shown("隐私保护"))
        }
    }

    @Test
    fun backBeforeThePageIsAllInReturnsToThePageBefore() {
        shownEntry = AppEntry.SETTINGS
        ActivityScenario.launch(ScreenActivity::class.java).use { screen ->
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.onAllNodesWithText("启动与更新").onFirst().performClick()
            compose.mainClock.advanceTimeBy(100)
            screen.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals(1, shown("隐私保护"))
            assertEquals(1, shown("启动与更新"))
        }
    }

    @Test
    fun aGestureGivenUpBeforeTheNextFrameLeavesThePageWhereItWas() {
        shownEntry = AppEntry.SETTINGS
        ActivityScenario.launch(ScreenActivity::class.java).use { screen ->
            compose.onAllNodesWithText("启动与更新").onFirst().performClick()
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            pull(screen, 0.4f)
            screen.onActivity { it.onBackPressedDispatcher.dispatchOnBackCancelled() }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals(0, shown("隐私保护"))
            compose.onNodeWithText("屏蔽开屏广告").assertIsDisplayed()
        }
    }

    @Test
    fun aFinishedGestureGoesBackAtOnceEvenWhileThePageWasStillComingIn() {
        shownEntry = AppEntry.SETTINGS
        ActivityScenario.launch(ScreenActivity::class.java).use { screen ->
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.onAllNodesWithText("启动与更新").onFirst().performClick()
            compose.mainClock.advanceTimeBy(112)
            pull(screen, 0.4f)
            compose.mainClock.advanceTimeBy(64)
            screen.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(64)
            screen.recreate()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals(1, shown("隐私保护"))
            assertEquals(0, shown("屏蔽开屏广告"))
        }
    }

    @Test
    fun aPageOpenedFromBilibiliDuringAGestureStays() {
        shownEntry = AppEntry.SETTINGS
        ActivityScenario.launch(ScreenActivity::class.java).use { screen ->
            compose.onAllNodesWithText("启动与更新").onFirst().performClick()
            compose.waitForIdle()
            pull(screen, 0.4f)
            shownEntry = AppEntry.MINE_EDITOR
            shownEntrySeq++
            compose.waitForIdle()
            assertEquals(1, shown("编辑视图"))
            assertEquals(0, shown("屏蔽开屏广告"))
            screen.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            assertEquals(1, shown("编辑视图"))
        }
    }

    private fun pull(screen: ActivityScenario<ScreenActivity>, progress: Float) {
        screen.onActivity {
            it.onBackPressedDispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            it.onBackPressedDispatcher.dispatchOnBackProgressed(BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT))
        }
        // Hands the gesture over without drawing a frame.
        compose.mainClock.scheduler.runCurrent()
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
    }

    private fun linkTo(on: Map<String, Boolean> = emptyMap(), texts: Map<String, String> = emptyMap()) =
        Link.Connected(FrameworkInfo("test", "1", 1), on, texts = texts)

    private fun reportOf(startedWith: Map<String, String>? = null) =
        StoredReport(Diagnostics("tv.danmaku.bili", "9.25.0 (1)", null, "remote", null, emptyList(), emptyList(), startedWith = startedWith), System.currentTimeMillis())

    private fun shown(text: String): Int = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    class ScreenActivity : ComponentActivity() {
        private val backup = ConfigBackup(this) {}
        private val updates by lazy { Updates(getSharedPreferences(Updates.PREFS, MODE_PRIVATE), { error("no install here") }, fetch = { error("no update check here") }) }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                SettingsScreen(
                    link = shownLink, report = shownReport, rescan = shownRescan, entry = shownEntry, entrySeq = shownEntrySeq, backup = backup, updates = updates,
                    onToggle = { _, _ -> }, onIntSetting = { _, _ -> }, onLinesSetting = { _, _ -> }, onRescan = { rescans++ }, onSimulateRename = { _, _ -> },
                    exporting = shownExporting, onExportLog = { exports++ }, onRestartHost = { restarts++ },
                )
            }
        }
    }

    private companion object {
        var shownLink by mutableStateOf<Link>(Link.Disconnected)
        var shownReport by mutableStateOf<StoredReport?>(null)
        var shownExporting by mutableStateOf(false)
        var exports = 0
        var restarts = 0
        var rescans = 0
        var shownRescan by mutableStateOf<Rescan>(Rescan.Idle)
        var shownEntry by mutableStateOf(AppEntry.HOME)
        var shownEntrySeq by mutableStateOf(0)
    }
}
