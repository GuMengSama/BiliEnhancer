package io.github.bilienhancer.app

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.AppEntry
import io.github.bilienhancer.core.Appearance
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.StatusCardStyle
import io.github.bilienhancer.core.Thrown
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pages about how the module does, in every state of it, drawn from made-up reports. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiagnosticsScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    init {
        // The background of a Miuix page is a shader, which only this way of drawing knows.
        System.setProperty("robolectric.pixelCopyRenderMode", "hardware")
    }

    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** Long ago, so that the pages show a whole date and draw the same every time. */
    private val at = 1_700_000_000_000L
    private val on = listOf(Features.FEED_AD, Features.SPLASH_AD, Features.REWARD_AD, Features.SPONSOR_SKIP, Features.PAUSE_AD)
    private val connected = Link.Connected(FrameworkInfo("LSPosed", "2.2.3", 102), Features.all.associate { it.key to (it.key in on) })
    private val bento = connected.copy(values = mapOf(Appearance.STATUS_CARD.key to StatusCardStyle.BENTO.ordinal))
    private val feedPoint = Features.byKey(Features.FEED_AD)!!.rules[0].point

    private fun statuses(vararg changed: Pair<String, HookStatus>): List<FeatureReport> {
        val works = on.associateWith { HookStatus.Active(if (it == Features.FEED_AD) 271 else 0) as HookStatus } + changed
        return Features.all.map { FeatureReport(it.key, works[it.key] ?: HookStatus.Off) }
    }

    private val normal = Diagnostics(
        "tv.danmaku.bili", "9.25.0 (9250300)", null, "remote", null, listOf(PointReport(feedPoint, PointStatus.Installed(Locator.NAME), 20)), statuses(), started = at - 60_000,
    )

    /** Two features that miss one point, one whose rule threw something long, and one that fails in another process only. */
    private val degraded = run {
        val missing = "tv.danmaku.bili.ui.splash.ad.page.VeryLongSplashAdvertisementFragment.onViewCreatedWithSavedState(android.view.View,android.os.Bundle)"
        val error = "ClassCastException: com.bilibili.pegasus.data.base.PegasusResponseWithAnUnusuallyLongName cannot be cast to java.util.List"
        val unhooked = HookStatus.Unhooked(listOf(missing))
        normal.copy(
            points = normal.points + PointReport(missing, PointStatus.NotFound("no method matches the fingerprint of 9.25.0"), 0),
            features = statuses(Features.SPLASH_AD to unhooked, Features.PAUSE_AD to unhooked, Features.FEED_AD to HookStatus.Failed(error)),
            elsewhere = listOf(ProcessFaults("tv.danmaku.bili:web", emptyList(), listOf(FeatureReport(Features.REWARD_AD, HookStatus.Failed("IllegalStateException: boom"))))),
        )
    }
    private val startFailed = normal.copy(thrown = listOf(Thrown("start", "IllegalStateException: boom", listOf("at y1.a(BiliEnhancerHost:12)"), at)))

    private class Scene(val name: String, val shown: Shown, val act: DiagnosticsScreensTest.() -> Unit = {})

    private val scenes = listOf(
        "normal" to Shown(connected, StoredReport(normal, at)), "degraded" to Shown(connected, StoredReport(degraded, at)), "start-failed" to Shown(connected, StoredReport(startFailed, at)),
        "no-answer" to Shown(connected, StoredReport(normal, at), Rescan.NoAnswer("n")), "refreshing" to Shown(connected, StoredReport(normal, at), Rescan.Waiting("n")),
        "no-report" to Shown(connected), "disconnected" to Shown(Link.Disconnected),
    ).flatMap { (name, shown) -> listOf(Scene("home-$name", shown), Scene("home-$name-bento", if (shown.link == connected) shown.copy(link = bento) else shown), Scene("status-$name", shown.copy(entry = AppEntry.STATUS))) } + listOf(
        Scene("status-degraded-details", Shown(connected, StoredReport(degraded, at), entry = AppEntry.STATUS)) {
            compose.onAllNodesWithText("技术细节").onFirst().performClick()
            compose.waitForIdle()
        },
        Scene("status-degraded-points", Shown(connected, StoredReport(degraded, at), entry = AppEntry.STATUS)) {
            reach("1 个 hook 点未装上（共 2 个）")
            compose.onNodeWithText("1 个 hook 点未装上（共 2 个）").performClick()
            compose.waitForIdle()
        },
        Scene("home-about", Shown(connected, StoredReport(normal, at))) { reach("反馈问题") },
    )

    private fun reach(text: String) {
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText(text))
        compose.waitForIdle()
    }

    private fun draw(variant: String, names: (String) -> Boolean = { true }) {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ScreenActivity::class.java))
        // The endless spinner would keep the clock from ever standing still.
        for (scene in scenes) if (names(scene.name)) {
            shown = scene.shown
            ActivityScenario.launch(ScreenActivity::class.java).use {
                compose.waitForIdle()
                scene.act(this)
                val folder = System.getenv("BILI_SCREENS") ?: return@use
                val bitmap = compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()
                File(folder, "${scene.name}$variant.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    @Test fun light() = draw("")

    @Test
    fun dark() {
        RuntimeEnvironment.setQualifiers("+night")
        draw("-dark")
    }

    @Test
    fun small() {
        RuntimeEnvironment.setQualifiers("w320dp-h568dp")
        RuntimeEnvironment.setFontScale(1.5f)
        draw("-small")
    }

    @Test
    fun whole() {
        RuntimeEnvironment.setQualifiers("h2400dp")
        draw("-whole") { !it.startsWith("home") }
    }

    data class Shown(
        val link: Link = Link.Connected(FrameworkInfo("LSPosed", "2.2.3", 102), mapOf(Features.FEED_AD to true)),
        val report: StoredReport? = null,
        val rescan: Rescan = Rescan.Idle,
        val entry: AppEntry = AppEntry.HOME,
    )

    class ScreenActivity : ComponentActivity() {
        private val backup = ConfigBackup(this) {}
        private val updates by lazy { Updates(getSharedPreferences(Updates.PREFS, MODE_PRIVATE), { error("no install here") }, fetch = { error("no update check here") }) }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                SettingsScreen(
                    link = shown.link, report = shown.report, rescan = shown.rescan, entry = shown.entry, backup = backup, updates = updates,
                    onToggle = { _, _ -> }, onIntSetting = { _, _ -> }, onLinesSetting = { _, _ -> }, onRescan = {}, onSimulateRename = { _, _ -> },
                )
            }
        }
    }

    private companion object {
        var shown by mutableStateOf(Shown())
    }
}
