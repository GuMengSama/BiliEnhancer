package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.SwitchPreferenceCompat
import com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.flags
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An activity whose intent says whether the settings activity was started for BiliEnhancer's page. */
class FakeActivity(private val inApp: Boolean) : Activity() {
    val started = ArrayList<Intent>()

    private val marked = object : Intent() {
        override fun getBooleanExtra(name: String?, defaultValue: Boolean) = if (name == "io.github.bilienhancer.in_app") inApp else defaultValue
    }

    override fun getIntent(): Intent = marked

    override fun startActivity(intent: Intent?) {
        started.add(intent!!)
    }
}

class InAppSettingsTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private val config = Config(Features.all).also { it.reload(flags(Features.TRACE to true)) }
    private val texts = HashMap<String, String>()

    private val sent = ArrayList<Write>()
    private var reply = PutResult(true)
    private val toasts = ArrayList<String>()

    /** Results come back on the main thread after the click returns, as in the host. */
    private val mainQueue = ArrayList<Runnable>()
    private val writer = ConfigWriter(log, { write -> sent.add(write); reply }, Executor { it.run() }, Executor { mainQueue.add(it) })

    private val answers = ArrayDeque<Any>()
    private val prompts = object : Prompts {
        override fun pick(context: Context, title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
            shown += "$title|${labels.joinToString(",")}|$checked"
            onPick(answers.removeFirst() as Int)
        }

        override fun edit(context: Context, title: String, hint: String, text: String, onSave: (String) -> Unit) {
            shown += "$title|$hint|$text"
            onSave(answers.removeFirst() as String)
        }

        override fun toast(context: Context, text: String) {
            toasts.add(text)
        }
    }
    private val shown = ArrayList<String>()

    private val moduleApp = object : ModuleApp(log) {
        var opened = 0

        override fun open(context: Context) {
            opened++
        }
    }
    private val inApp = InAppSettings(xposed, log, Features.all, config, { texts[it] }, writer, moduleApp, prompts)

    private val create = WatermarkSettingsPrefFragment::class.java.getDeclaredMethod("onCreatePreferences", android.os.Bundle::class.java, String::class.java)

    private fun flush() {
        while (mainQueue.isNotEmpty()) mainQueue.removeAt(0).run()
    }

    private fun page(inApp: Boolean): WatermarkSettingsPrefFragment {
        this.inApp.point.scan(testLoader)
        return WatermarkSettingsPrefFragment().also {
            it.activity = FakeActivity(inApp)
            xposed.call(create, it, null, null)
        }
    }

    private fun groups(page: WatermarkSettingsPrefFragment) = List(page.screen.preferenceCount) { page.screen.getPreference(it) as PreferenceGroup }

    private fun rows(group: PreferenceGroup) = List(group.preferenceCount) { group.getPreference(it) }

    private fun row(page: WatermarkSettingsPrefFragment, key: String): Preference =
        groups(page).flatMap(::rows).single { it.key == "bilienhancer:$key" }

    @Test
    fun theCarrierPointIsNamedByItsMethodIdAndHooksTheHostPage() {
        assertEquals(
            "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment.onCreatePreferences(android.os.Bundle,java.lang.String)",
            inApp.point.id,
        )
        inApp.point.scan(testLoader)
        assertEquals(PointStatus.Installed(Locator.NAME), inApp.point.status)
        assertEquals(listOf(create), xposed.hooks.map { it.target })
    }

    @Test
    fun withoutTheMarkerTheHostsPageIsLeftAlone() {
        val page = page(inApp = false)
        assertEquals(1, page.screen.preferenceCount)
        assertEquals(listOf<CharSequence?>("反馈", "关于哔哩哔哩", "Advanced"), rows(page.category).map { it.title })
        assertTrue(rows(page.category).all { it.key == null && it.isPersistent })
    }

    @Test
    fun aPageWithoutAnActivityIsLeftAlone() {
        inApp.point.scan(testLoader)
        val page = WatermarkSettingsPrefFragment()
        xposed.call(create, page, null, null)
        assertEquals(listOf<CharSequence?>("反馈", "关于哔哩哔哩", "Advanced"), rows(page.category).map { it.title })
    }

    @Test
    fun theMarkerReplacesTheRowsWithOneGroupPerCategoryAndAStatusGroup() {
        val page = page(inApp = true)
        val expected = Category.entries.filter { c -> Features.all.any { it.category == c } }.map { it.title }
        assertEquals(expected + listOf(null), groups(page).map { it.title })
        for (category in Category.entries.filter { c -> Features.all.any { it.category == c } }) {
            val group = groups(page).single { it.title == category.title }
            val switches = rows(group).filterIsInstance<SwitchPreferenceCompat>()
            assertEquals(Features.all.filter { it.category == category }.map { it.title }, switches.map { it.title })
        }
        assertEquals(listOf("运行状态"), rows(groups(page).last()).map { it.title })
    }

    @Test
    fun everyFeatureHasOneSwitchShowingTheConfigsStateAndNothingTheHostSaves() {
        val page = page(inApp = true)
        val switches = groups(page).flatMap(::rows).filterIsInstance<SwitchPreferenceCompat>()
        assertEquals(Features.all.map { "bilienhancer:${it.key}" }.sorted(), switches.map { it.key }.sorted())
        for (feature in Features.all) {
            val switch = row(page, feature.key) as SwitchPreferenceCompat
            assertEquals(feature.title, switch.title)
            assertEquals(feature.summary, switch.summary)
            assertEquals(feature.key, config.isEnabled(feature.key), switch.isChecked)
        }
        assertTrue(config.isEnabled(Features.TRACE))
        assertTrue(groups(page).flatMap(::rows).all { !it.isPersistent && !it.isIconSpaceReserved })
        assertEquals("a row per feature plus a row per setting plus the status row", Features.all.size + Features.all.count { it.setting != null } + 1, groups(page).flatMap(::rows).size)
    }

    @Test
    fun aSettingRowFollowsItsSwitchAndIsEnabledWithIt() {
        val page = page(inApp = true)
        val level = row(page, "reply_level_min")
        assertFalse(level.isEnabled)
        val switch = row(page, Features.REPLY_LEVEL) as SwitchPreferenceCompat
        switch.performClick()
        assertTrue(level.isEnabled)
        switch.performClick()
        assertFalse(level.isEnabled)
    }

    @Test
    fun flippingASwitchSendsOnePutWithItsKeyAndValue() {
        val page = page(inApp = true)
        val switch = row(page, Features.SPLASH_AD) as SwitchPreferenceCompat
        switch.performClick()
        flush()
        assertEquals(listOf<Write>(Write.Flag(Features.SPLASH_AD, true)), sent)
        assertTrue(switch.isChecked)
        assertTrue(toasts.isEmpty())
        switch.performClick()
        flush()
        assertEquals(Write.Flag(Features.SPLASH_AD, false), sent.last())
        assertEquals(2, sent.size)
    }

    @Test
    fun aRefusedPutTakesTheSwitchAndItsSettingRowBackAndNamesTheReason() {
        val page = page(inApp = true)
        val switch = row(page, Features.REPLY_LEVEL) as SwitchPreferenceCompat
        reply = PutResult(false, "框架未连接")
        switch.performClick()
        assertTrue("shown at once", switch.isChecked)
        flush()
        assertFalse(switch.isChecked)
        assertFalse(row(page, "reply_level_min").isEnabled)
        assertEquals(listOf("保存失败：框架未连接"), toasts)
    }

    @Test
    fun aChoiceRowShowsTheCurrentLabelAndSavesWhatIsPicked() {
        val page = page(inApp = true)
        val level = row(page, "reply_level_min")
        assertEquals("Lv3", level.summary)
        answers.add(4)
        level.performClick()
        assertEquals(listOf("最低等级|Lv1,Lv2,Lv3,Lv4,Lv5,Lv6|2"), shown)
        assertEquals("Lv5", level.summary)
        flush()
        assertEquals(listOf<Write>(Write.Number("reply_level_min", 5)), sent)
        assertTrue(toasts.isEmpty())
    }

    @Test
    fun pickingTheCurrentChoiceSavesNothing() {
        val page = page(inApp = true)
        answers.add(2)
        row(page, "reply_level_min").performClick()
        flush()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun aRefusedChoiceGoesBackToTheLabelBeforeAndTheNextDialogStartsFromIt() {
        val page = page(inApp = true)
        val level = row(page, "reply_level_min")
        reply = PutResult(false, "BiliEnhancer 没有回应")
        answers.add(0)
        level.performClick()
        flush()
        assertEquals("Lv3", level.summary)
        assertEquals(listOf("保存失败：BiliEnhancer 没有回应"), toasts)
        answers.add(2)
        level.performClick()
        assertTrue(shown.last().endsWith("|2"))
    }

    @Test
    fun aLinesRowShowsTheStoredTextAndSavesWhatIsTyped() {
        texts["reply_block_names"] = "甲\n乙"
        val page = page(inApp = true)
        val names = row(page, "reply_block_names")
        assertEquals("2 个", names.summary)
        answers.add("甲\n乙\n/(/")
        names.performClick()
        assertTrue(shown.single().endsWith("|甲\n乙"))
        assertEquals("3 个，第 3 行正则无效", names.summary)
        flush()
        assertEquals(listOf<Write>(Write.Text("reply_block_names", "甲\n乙\n/(/")), sent)
    }

    @Test
    fun anEmptyLinesRowSaysItIsNotSetAndARefusedTextComesBack() {
        val page = page(inApp = true)
        val names = row(page, "reply_block_names")
        assertEquals("未设置", names.summary)
        reply = PutResult(false, "框架未连接")
        answers.add("丙")
        names.performClick()
        assertEquals("1 个", names.summary)
        flush()
        assertEquals("未设置", names.summary)
        assertEquals(1, toasts.size)
    }

    @Test
    fun theStatusRowOpensTheModuleApp() {
        val page = page(inApp = true)
        val status = rows(groups(page).last()).single()
        assertEquals("查看各功能在当前版本是否生效", status.summary)
        assertEquals(0, moduleApp.opened)
        status.performClick()
        assertEquals(1, moduleApp.opened)
    }

    @Test
    fun aHostWithoutSwitchPreferencesLeavesTheCarrierPointNotFoundAndUnhooked() {
        inApp.point.scan(HidingLoader(setOf("androidx.preference.SwitchPreferenceCompat")))
        assertEquals(PointStatus.NotFound("class androidx.preference.SwitchPreferenceCompat"), inApp.point.status)
        assertTrue(xposed.hooks.isEmpty())
    }

    @Test
    fun openingStartsTheHostsSettingsActivityFromAnyContext() {
        val activity = FakeActivity(inApp = false)
        assertTrue(inApp.open(activity))
        assertEquals(1, activity.started.size)
        assertNull(log.warns.firstOrNull())
    }

    @Test
    fun aRefusedStartIsLoggedAndReportedAsNotOpened() {
        val refusing = object : Activity() {
            override fun startActivity(intent: Intent?) = throw SecurityException("no")
        }
        assertFalse(inApp.open(refusing))
        assertEquals(listOf("settings entry: could not open com.bilibili.app.preferences.BiliPreferencesActivity"), log.warns)
    }
}
