package io.github.bilienhancer.app

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Location
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.LocationsCodec
import io.github.bilienhancer.core.MineTargets
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.foundAt
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowAppTask
import org.robolectric.shadows.ShadowToast
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsActivityTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val framework = FakeFramework()

    @Before
    fun connect() {
        restartReportStore()
        framework.connect()
    }

    @After
    fun disconnect() = framework.disconnect()

    private fun open(entry: AppEntry) =
        ActivityScenario.launch<SettingsActivity>(Intent(app, SettingsActivity::class.java).putExtra(Contract.EXTRA_ENTRY, entry.name))

    private fun openCategory(title: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
        compose.onNodeWithText(title).performClick()
        compose.waitForIdle()
    }

    /** Writes answer from another thread, so what they post to the main thread has to be run too. */
    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, WAIT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun shows(switch: String, state: SemanticsMatcher) =
        compose.onAllNodes(state and hasAnyAncestor(hasText(switch))).fetchSemanticsNodes().size == 1

    @Test
    fun aRefusedSwitchGoesBackAndSaysSoAndAnAcceptedOneReachesBilibili() {
        open(AppEntry.SETTINGS).use {
            openCategory("启动与更新")
            val switch = Features.byKey(Features.SPLASH_AD)!!.title
            framework.refuses = true
            compose.onNodeWithText(switch).performClick()
            waitFor("the refusal is told") { ShadowToast.shownToastCount() > 0 }
            assertEquals("保存失败：框架拒绝写入", ShadowToast.getTextOfLatestToast())
            assertTrue("the switch is off again", shows(switch, isOff()))

            framework.refuses = false
            compose.onNodeWithText(switch).performClick()
            waitFor("the switch is stored") { framework.stored[Features.SPLASH_AD] == true }
            waitFor("the switch is on") { shows(switch, isOn()) }
        }
    }

    @Test
    fun aTapMadeWhileTheFrameworkStillTakesTheLastOneBuildsOnIt() {
        open(AppEntry.SETTINGS).use {
            openCategory("启动与更新")
            val switch = compose.onNodeWithText(Features.byKey(Features.SPLASH_AD)!!.title)
            synchronized(framework.stored) {
                switch.performClick()
                switch.performClick()
            }
            waitFor("both taps are stored") { framework.stored[Features.SPLASH_AD] == false }
        }
        open(AppEntry.MINE_EDITOR).use {
            synchronized(framework.stored) {
                compose.onNodeWithText("我的课程").performClick()
                compose.onNodeWithText("个性装扮").performClick()
            }
            waitFor("both tiles are stored") { MineTargets.parse(framework.stored[Features.MINE_PURIFY_HIDDEN] as? String).size == 2 }
        }
    }

    @Test
    fun bilibiliIsToldWhenTheFrameworkRefusesAndTheOldValueStays() {
        val prefs = ConfigChannel.prefs()!!
        assertEquals(PutResult(true), put(Features.all, "hide_bottom_tabs", "home") { prefs })
        framework.refuses = true
        assertEquals(PutResult(false, "框架拒绝写入"), put(Features.all, "hide_bottom_tabs", "publish") { prefs })
        assertEquals("home", prefs.getString("hide_bottom_tabs", null))
        assertEquals("home", framework.stored["hide_bottom_tabs"])
    }

    @Test
    fun rescanningForgetsWhatABrokenScanLeftAndOpeningThePageDoesNot() {
        val answers = mapOf(
            "found" to foundAt("La;->b()V"),
            "none" to Location.Missed("0 matches"),
            "crashed" to Location.Missed("scan crashed"),
            "failed" to Location.Missed("scan failed: UnsatisfiedLinkError: dexkit"),
            "query" to Location.Missed("query failed: IllegalStateException: x"),
        )
        framework.disconnect()
        val scanned = FakeFramework(Contract.KEY_LOCATIONS to LocationsCodec.encode(Locations("host.apk", "module.apk", answers)))
        scanned.connect()
        fun stored() = LocationsCodec.decode(scanned.stored[Contract.KEY_LOCATIONS] as String)!!.points.keys
        open(AppEntry.STATUS).use {
            waitFor("the page asks for a report") { Contract.KEY_REPORT_REQUEST in scanned.stored }
            assertEquals(answers.keys, stored())
            val automatic = scanned.stored[Contract.KEY_REPORT_REQUEST]
            compose.onNodeWithText("重新扫描").performClick()
            waitFor("the button asks again") { scanned.stored[Contract.KEY_REPORT_REQUEST] != automatic }
            assertEquals(setOf("found", "none"), stored())
        }
        scanned.disconnect()
    }

    private val launcher = ComponentName(Contract.HOST_PACKAGE, "${Contract.HOST_PACKAGE}.MainActivityV2")

    private fun installHost() = shadowOf(app.packageManager).run {
        addActivityIfNotPresent(launcher)
        addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    /** Stores a report of a Bilibili that started [ago] milliseconds before the module was updated, or after it when negative. */
    private fun hostStarted(ago: Long?, module: String = "1.3.0 (6) abc") {
        val started = ago?.let { moduleUpdatedAt(app) - it }
        ReportStore.put(app, Diagnostics(Contract.HOST_PACKAGE, "9.26.0 (1)", null, "remote", null, emptyList(), emptyList(), started = started, module = module))
    }

    private fun clickRestart() {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("重启哔哩哔哩"))
        compose.onNodeWithText("重启哔哩哔哩").performClick()
    }

    private fun tapRestart(): Intent {
        clickRestart()
        return waitForStart()
    }

    private fun waitForStart(): Intent {
        var started: Intent? = null
        waitFor("something opens") {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            started = shadowOf(app).nextStartedActivity
            started != null
        }
        return started!!
    }

    @Test
    fun aBilibiliThatRunsWithoutThisModuleIsLeftToTheUserUntilItIsStopped() {
        installHost()
        open(AppEntry.HOME).use {
            waitFor("the page is connected") { Contract.KEY_REPORT_REQUEST in framework.stored }
            assertEquals("no report yet", Settings.ACTION_APPLICATION_DETAILS_SETTINGS, tapRestart().action)
            assertEquals("无法确认哔哩哔哩已加载当前版本的模块，请强行停止后重新打开", ShadowToast.getTextOfLatestToast())
            hostStarted(ago = 1000)
            assertEquals("started before the update", Settings.ACTION_APPLICATION_DETAILS_SETTINGS, tapRestart().action)
            hostStarted(ago = 1000, module = "1.4.0 (7) abc")
            assertEquals("the module before the update restarts it", launcher, tapRestart().component)
            hostStarted(ago = 1000)

            val host = shadowOf(app.packageManager).getInternalMutablePackageInfo(Contract.HOST_PACKAGE).applicationInfo!!
            host.flags = host.flags or ApplicationInfo.FLAG_STOPPED
            assertEquals(launcher, tapRestart().component)
        }
    }

    @Test
    fun withoutAStartTimeOnlyAModuleKnownToRestartBilibiliIsAsked() {
        installHost()
        hostStarted(ago = null)
        open(AppEntry.HOME).use {
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, tapRestart().action)
            hostStarted(ago = null, module = "1.4.0 (7) abc")
            assertEquals(launcher, tapRestart().component)
        }
    }

    @Test
    fun restartWaitsForTheSettingToReachBilibili() {
        installHost()
        hostStarted(ago = -1000)
        open(AppEntry.HOME).use {
            waitFor("the page is connected") { Contract.KEY_REPORT_REQUEST in framework.stored }
            synchronized(framework.stored) {
                compose.onNodeWithContentDescription("切换状态卡样式").performClick()
                clickRestart()
                compose.waitForIdle()
                assertNull(shadowOf(app).nextStartedActivity)
            }
            assertEquals(launcher, waitForStart().component)
            assertTrue(Appearance.STATUS_CARD.key in framework.stored)
        }
    }

    @Test
    fun bilibiliRemovedWhileRestartWaitsIsReportedMissing() {
        installHost()
        hostStarted(ago = -1000)
        open(AppEntry.HOME).use {
            waitFor("the page is connected") { Contract.KEY_REPORT_REQUEST in framework.stored }
            synchronized(framework.stored) {
                compose.onNodeWithContentDescription("切换状态卡样式").performClick()
                clickRestart()
                shadowOf(app.packageManager).removePackage(Contract.HOST_PACKAGE)
            }
            waitFor("the missing app is reported") { ShadowToast.shownToastCount() > 0 }
            assertEquals("没有找到哔哩哔哩", ShadowToast.getTextOfLatestToast())
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }

    @Test
    fun aRefusedSettingCancelsOnlyTheRestartWaitingForIt() {
        installHost()
        hostStarted(ago = -1000)
        // Hold the opening report request so the setting behind it is refused only after the tap.
        val page = synchronized(framework.stored) {
            open(AppEntry.HOME).also {
                compose.onNodeWithContentDescription("切换状态卡样式").performClick()
                clickRestart()
                framework.refuses = true
            }
        }
        page.use {
            waitFor("the refusal is told") { ShadowToast.shownToastCount() > 0 }
            assertEquals("保存失败：框架拒绝写入", ShadowToast.getTextOfLatestToast())
            assertNull(shadowOf(app).nextStartedActivity)
            framework.refuses = false
            assertEquals(launcher, tapRestart().component)
        }
        waitFor("the page withdraws its request") { Contract.KEY_REPORT_REQUEST !in framework.stored }
        assertNull("only the second tap opens Bilibili", shadowOf(app).nextStartedActivity)
        assertEquals(1, ShadowToast.shownToastCount())
    }

    @Test
    fun aRefusedWithdrawalAndReportRequestDoNotCancelRestart() {
        installHost()
        hostStarted(ago = -1000)
        val page = synchronized(framework.stored) {
            open(AppEntry.HOME).also {
                // Queue a withdrawal and a new request behind the first one.
                it.moveToState(Lifecycle.State.CREATED)
                it.moveToState(Lifecycle.State.RESUMED)
                clickRestart()
                framework.refuses = true
            }
        }
        page.use {
            assertEquals(launcher, waitForStart().component)
            assertEquals(0, ShadowToast.shownToastCount())
        }
    }

    @Test
    fun restartingOpensTheFirstPageInANewTaskWithTheTimeOfTheRequest() {
        installHost()
        hostStarted(ago = -1000)
        open(AppEntry.HOME).use {
            waitFor("the page is connected") { Contract.KEY_REPORT_REQUEST in framework.stored }
            val before = SystemClock.elapsedRealtime()
            val started = tapRestart()
            assertEquals(launcher, started.component)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK, started.flags)
            assertTrue(started.getLongExtra(Contract.EXTRA_RESTART_REQUEST, -1) in before..SystemClock.elapsedRealtime())
        }
    }

    private fun launcherEntries() = app.packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName), 0)
        .map { it.activityInfo.name }

    @Test
    fun hidingTheIconTakesTheLauncherEntryAwayAndLeavesTheOtherWaysIn() {
        val switch = "隐藏桌面图标"
        assertEquals(listOf(Contract.LAUNCHER_ALIAS), launcherEntries())
        open(AppEntry.HOME).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(switch))
            assertTrue(shows(switch, isOff()))
            compose.onNodeWithText(switch).performClick()
            waitFor("the switch is on") { shows(switch, isOn()) }
            assertEquals(emptyList<String>(), launcherEntries())
            assertEquals("已隐藏，可从框架管理器或哔哩哔哩内的设置页打开", ShadowToast.getTextOfLatestToast())
            assertEquals(Contract.SETTINGS_ACTIVITY, app.packageManager.getLaunchIntentForPackage(app.packageName)?.component?.className)
            val fromManagers = Intent(Intent.ACTION_MAIN).addCategory("de.robv.android.xposed.category.MODULE_SETTINGS").setPackage(app.packageName)
            assertEquals(listOf(Contract.SETTINGS_ACTIVITY), app.packageManager.queryIntentActivities(fromManagers, 0).map { it.activityInfo.name })
        }
        open(AppEntry.SETTINGS).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(switch))
            assertTrue("a page opened later knows", shows(switch, isOn()))
            compose.onNodeWithText(switch).performClick()
            waitFor("the switch is off") { shows(switch, isOff()) }
            assertEquals(listOf(Contract.LAUNCHER_ALIAS), launcherEntries())
        }
    }

    /** What the system lists for an app without a launcher entry. */
    private fun standIn(): LauncherActivityInfo {
        val internal = Shadow.newInstanceOf("android.content.pm.LauncherActivityInfoInternal")
        ReflectionHelpers.setField(internal, "mComponentName", ComponentName(app, "android.app.AppDetailsActivity"))
        return Shadow.newInstanceOf(LauncherActivityInfo::class.java).also { ReflectionHelpers.setField(it, "mInternal", internal) }
    }

    @Test
    fun anIconTheSystemPutsInPlaceOfTheHiddenOneIsToldWithTheWayToRemoveIt() {
        shadowOf(app.getSystemService(LauncherApps::class.java)).addActivity(Process.myUserHandle(), standIn())
        open(AppEntry.HOME).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("隐藏桌面图标"))
            compose.onNodeWithText("隐藏桌面图标").performClick()
            val hint = "系统仍显示占位图标，可在 LSPosed 或 Vector 管理器中关闭，NPatch 见 WIKI"
            waitFor("the page says so") { compose.onAllNodesWithText(hint).fetchSemanticsNodes().size == 1 }
            assertEquals(hint, ShadowToast.getTextOfLatestToast())
        }
    }

    @Test
    fun aSystemThatRefusesToListTheEntriesStillLetsThePageOpenAndBringTheIconBack() {
        shadowOf(app).setSystemService(Context.LAUNCHER_APPS_SERVICE, null)
        LauncherIcon(app).hide(true)
        open(AppEntry.SETTINGS).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("隐藏桌面图标"))
            compose.onNodeWithText("隐藏桌面图标").performClick()
            waitFor("the switch is off") { shows("隐藏桌面图标", isOff()) }
            assertEquals(listOf(Contract.LAUNCHER_ALIAS), launcherEntries())
        }
    }

    @Test
    fun settingsOpenedFromBilibiliLeadToTheHomePage() {
        open(AppEntry.SETTINGS).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("BiliEnhancer 主页"))
            compose.onNodeWithText("BiliEnhancer 主页").performClick()
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(Contract.SETTINGS_ACTIVITY, opened.component?.className)
            assertEquals(AppEntry.HOME, AppEntry.of(opened.getStringExtra(Contract.EXTRA_ENTRY)))
        }
    }

    /** Whether an activity started by [intent] on top of a task that [base] began closes at once. */
    private fun closesOnTopOf(base: String, intent: Intent): Boolean {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java, intent)
        val activity = controller.get()
        shadowOf(activity).setIsTaskRoot(false)
        val task = ShadowAppTask.newInstance()
        shadowOf(task).setTaskInfo(ActivityManager.RecentTaskInfo().apply {
            taskId = activity.taskId
            baseActivity = ComponentName(base, "Base")
        })
        shadowOf(app.getSystemService(ActivityManager::class.java)).setAppTasks(listOf(task))
        controller.create()
        return activity.isFinishing.also { controller.destroy() }
    }

    @Test
    fun openingTheModuleAgainShowsTheOpenPageInsteadOfASecondOne() {
        val fromManager = Intent(Intent.ACTION_MAIN)
        assertTrue(closesOnTopOf(app.packageName, fromManager))
        assertFalse("a manager that opens it in its own task", closesOnTopOf("org.lsposed.manager", fromManager))
        assertFalse("the home row of the settings page", closesOnTopOf(app.packageName, Intent()))
    }

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
