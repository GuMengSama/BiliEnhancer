package io.github.bilienhancer.app

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Apk
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Release
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onCompletion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class UpdatesTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun reset() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ScreenActivity::class.java))
        entry = AppEntry.HOME
        checks = 0
        installs.clear()
        steps = Channel(Channel.UNLIMITED)
        stopped = false
        install = { steps.consumeAsFlow().onCompletion { stopped = true } }
        answer = { newer }
        updates = newUpdates()
    }

    private fun open() = ActivityScenario.launch(ScreenActivity::class.java)

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun waitFor(text: String) = compose.waitUntil(text, 10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        shown(text) > 0
    }

    private fun tap(row: String) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(row))
        compose.onNodeWithText(row).performClick()
        compose.waitForIdle()
    }

    private fun find() {
        tap("检查更新")
        waitFor("修复崩溃")
    }

    private fun press(button: String) {
        compose.onNodeWithText(button).performClick()
        compose.waitForIdle()
    }

    @Test
    fun aNewerVersionIsDownloadedAndHandedToTheSystemOnce() {
        open().use { screen ->
            find()
            press("下载并安装")
            assertEquals(newer.apk, installs.single())
            steps.trySend(InstallStep.Downloading(43))
            // The row behind the dialog and the button in it.
            waitFor("正在下载 43%")
            steps.trySend(InstallStep.Confirm(Intent("ask")))
            waitFor("安装")
            assertEquals("ask", shadowOf(app).nextStartedActivity.action)
            screen.recreate()
            compose.waitForIdle()
            assertNull("turning the screen does not ask again", shadowOf(app).nextStartedActivity)
            press("安装")
            assertEquals("ask", shadowOf(app).nextStartedActivity.action)
            steps.close()
            waitFor("下载并安装")
        }
    }

    @Test
    fun cancellingStopsTheDownload() {
        open().use {
            find()
            press("下载并安装")
            steps.trySend(InstallStep.Downloading(43))
            waitFor("正在下载 43%")
            press("取消")
            assertEquals(InstallState.None, updates.install)
            compose.waitUntil(10_000) { stopped }
        }
    }

    /** A blocked read ends after the cancel, with an error of its own. */
    @Test
    fun aCancelledDownloadThatFailsLaterLeavesTheNextOneAlone() {
        val release = CountDownLatch(1)
        val running = AtomicInteger()
        var overlapped = false
        install = { _ ->
            flow {
                if (running.incrementAndGet() > 1) overlapped = true
                try {
                    if (installs.size == 1) {
                        emit(InstallStep.Downloading(10))
                        release.await()
                        throw IOException("请求超时")
                    }
                    emit(InstallStep.Downloading(27))
                    awaitCancellation()
                } finally {
                    running.decrementAndGet()
                }
            }.flowOn(Dispatchers.IO)
        }
        open().use {
            find()
            press("下载并安装")
            waitFor("正在下载 10%")
            press("取消")
            find()
            press("下载并安装")
            release.countDown()
            waitFor("正在下载 27%")
            assertEquals(InstallState.Running(InstallStep.Downloading(27)), updates.install)
            assertFalse(overlapped)
        }
    }

    @Test
    fun aSystemWithoutAnInstallPageSaysSo() {
        shadowOf(app).checkActivities(true)
        open().use {
            find()
            press("下载并安装")
            steps.trySend(InstallStep.Confirm(Intent("ask")))
            waitFor("更新失败：无法打开系统安装页")
            assertEquals(1, shown("重试"))
        }
    }

    @Test
    fun aFailedInstallCanBeTriedAgainOrLeftToTheBrowser() {
        open().use {
            find()
            press("下载并安装")
            steps.close(IOException("请求超时"))
            waitFor("重试")
            assertTrue(shown("更新失败：请求超时") > 0)
            steps = Channel(Channel.UNLIMITED)
            press("重试")
            assertEquals(2, installs.size)
            steps.close(IOException("请求超时"))
            waitFor("浏览器下载")
            press("浏览器下载")
            assertEquals(newer.apk!!.url, shadowOf(app).nextStartedActivity.dataString)
        }
    }

    @Test
    fun aReleaseWithoutAnApkOpensItsPage() {
        answer = { newer.copy(apk = null) }
        open().use {
            find()
            press("浏览器下载")
            assertEquals(newer.page, shadowOf(app).nextStartedActivity.dataString)
        }
    }

    @Test
    fun theInstalledVersionIsTheLatest() {
        answer = { newer.copy(version = "1.0.0") }
        open().use {
            tap("检查更新")
            compose.waitUntil(10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                updates.state == UpdateState.Latest
            }
            assertEquals(0, shown("下载并安装"))
        }
    }

    @Test
    fun aFailureSaysWhyAndCanBeTriedAgain() {
        answer = { throw IOException("连接失败") }
        open().use {
            tap("检查更新")
            waitFor("检查失败：连接失败")
            answer = { newer }
            tap("检查更新")
            waitFor("修复崩溃")
        }
    }

    @Test
    fun nothingIsAskedUntilTheAutomaticCheckIsOnAndThenOncePerOpening() {
        open().use { tap("自动检查更新") }
        assertEquals("switching it on asks nothing yet", 0, checks)

        updates = newUpdates()
        open().use { screen ->
            waitFor("修复崩溃")
            compose.onNodeWithText("取消").performClick()
            screen.recreate()
            compose.waitForIdle()
            assertEquals("turning the screen asks nothing", 1, checks)
            assertEquals(0, shown("修复崩溃"))
        }
    }

    @Test
    fun theSettingsOpenedFromBilibiliAskNothing() {
        updates.changeAutomatic(true)
        entry = AppEntry.SETTINGS
        open().use { compose.waitForIdle() }
        assertEquals(0, checks)
    }

    @Test
    fun tagsAreShownAndAddedOrFixedHeadingsAreHidden() {
        answer = {
            Release(
                "1.3.0",
                Release.parseNotes(
                    """
                    ## 新功能

                    - **导出日志**　保存运行日志。

                    ## 修复

                    - **悬浮底栏**　修复启动页问题。
                    - **隐私保护**　覆盖桌面小组件。
                    """.trimIndent(),
                ),
                "https://example.com/page",
                Apk("https://example.com/BiliEnhancer.apk", 4_832_496, null),
            )
        }
        open().use {
            tap("检查更新")
            waitFor("导出日志")
            assertEquals(1, shown("新增"))
            assertEquals("only the two fix items carry the 修复 tag, not the heading", 2, shown("修复"))
            assertEquals(0, shown("新功能"))
            assertEquals(1, shown("当前 1.0.0 · 4.8 MB"))
        }
    }

    @Test
    fun otherHeadingsAndOrderedNumbersAreShownWithoutTags() {
        answer = {
            Release(
                "1.2.0",
                Release.parseNotes(
                    """
                    ## 迁移步骤

                    1. 导出配置。
                    2. 安装新版。

                    ## 变更

                    - 包名已更换。
                    """.trimIndent(),
                ),
                "https://example.com/page",
                Apk("https://example.com/BiliEnhancer.apk", 4_832_496, null),
            )
        }
        open().use {
            tap("检查更新")
            waitFor("迁移步骤")
            assertEquals(1, shown("变更"))
            assertEquals(1, shown("1."))
            assertEquals(1, shown("2."))
            assertEquals(0, shown("新增"))
            assertEquals(0, shown("修复"))
        }
    }

    @Test
    fun tappingALinkInTheNotesOpensItsUrl() {
        val wiki = "https://github.com/GuMengSama/BiliEnhancer/blob/v1.3.0/WIKI.md"
        val compare = "https://github.com/GuMengSama/BiliEnhancer/compare/v1.2.0...v1.3.0"
        answer = {
            Release(
                "1.3.0",
                Release.parseNotes("[功能说明]($wiki) · [完整变更]($compare)"),
                "https://example.com/page",
                Apk("https://example.com/BiliEnhancer.apk", 4_832_496, null),
            )
        }
        open().use {
            tap("检查更新")
            waitFor("功能说明")
            press("功能说明")
            val first = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, first.action)
            assertEquals(wiki, first.dataString)
            press("完整变更")
            val second = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, second.action)
            assertEquals(compare, second.dataString)
        }
    }

    @Test
    fun missingApkLeavesOutTheSize() {
        answer = { newer.copy(apk = null) }
        open().use {
            find()
            assertEquals(1, shown("当前 1.0.0"))
            assertEquals(0, compose.onAllNodesWithText("当前 1.0.0 ·", substring = true).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun anEmptyBodyShowsOnlyHeaderAndButtons() {
        answer = { newer.copy(notes = emptyList()) }
        open().use {
            tap("检查更新")
            waitFor("当前 1.0.0 · 42 B")
            assertEquals(1, shown("取消"))
            assertEquals(1, shown("下载并安装"))
        }
    }

    private fun newUpdates() = Updates(app.getSharedPreferences(Updates.PREFS, Context.MODE_PRIVATE), installer = { apk ->
        installs += apk
        install(apk)
    }, installed = "1.0.0", fetch = {
        checks++
        answer()
    })

    class ScreenActivity : ComponentActivity() {
        private val backup = ConfigBackup(this) {}

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                SettingsScreen(
                    link = Link.Disconnected, report = null, rescan = Rescan.Idle, entry = entry, backup = backup, updates = updates,
                    onToggle = { _, _ -> }, onIntSetting = { _, _ -> }, onLinesSetting = { _, _ -> }, onRescan = {}, onSimulateRename = { _, _ -> },
                )
            }
        }
    }

    private companion object {
        val newer = Release("1.1.0", Release.parseNotes("修复崩溃"), "https://example.com/page", Apk("https://example.com/BiliEnhancer.apk", 42, null))
        val installs = ArrayList<Apk>()
        var steps = Channel<InstallStep>(Channel.UNLIMITED)
        var install: (Apk) -> Flow<InstallStep> = { emptyFlow() }
        @Volatile var stopped = false
        lateinit var updates: Updates
        var entry = AppEntry.HOME
        @Volatile var answer: () -> Release = { newer }
        @Volatile var checks = 0
    }
}
