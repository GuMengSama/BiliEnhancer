package io.github.bilienhancer.hook

import androidx.preference.Preference
import com.bilibili.app.preferences.BiliPreferencesActivity.BiliPreferencesFragment
import com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment
import com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.foundAt
import io.github.bilienhancer.fakehost.FakeSettingsPage
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsEntryTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private var connected = false
    private val moduleApp = object : ModuleApp(log) {
        var opened = 0

        override fun open(context: android.content.Context) {
            opened++
            super.open(context)
        }
    }
    private val inApp = InAppSettings(xposed, log, Features.all, Config(Features.all), { null }, ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }), moduleApp)
    private val entry = SettingsEntry(xposed, log, inApp, moduleApp) { connected }

    private val phone = BiliPreferencesFragment::class.java
    private val tablet = WideBiliPreferencesFragment::class.java
    private val carrier = WatermarkSettingsPrefFragment::class.java.getDeclaredMethod("onCreatePreferences", android.os.Bundle::class.java, String::class.java)

    private fun create(page: Class<*>) =
        page.getDeclaredMethod("onCreatePreferences", android.os.Bundle::class.java, String::class.java)

    private fun click(page: Class<*>) = page.getDeclaredMethod("onPreferenceTreeClick", Preference::class.java)

    private fun titles(page: FakeSettingsPage) = (0 until page.category.preferenceCount).map { page.category.getPreference(it).title }

    @Test
    fun hasACreateAndAClickPointForEachLayoutAndTheCarrierNamedByTheirMethodIds() {
        assertEquals(
            listOf(
                "com.bilibili.app.preferences.BiliPreferencesActivity\$BiliPreferencesFragment.onCreatePreferences(android.os.Bundle,java.lang.String)",
                "com.bilibili.app.preferences.BiliPreferencesActivity\$BiliPreferencesFragment.onPreferenceTreeClick(androidx.preference.Preference)",
                "com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment.onCreatePreferences(android.os.Bundle,java.lang.String)",
                "com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment.onPreferenceTreeClick(androidx.preference.Preference)",
                "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment.onCreatePreferences(android.os.Bundle,java.lang.String)",
            ),
            entry.points.map { it.id },
        )
    }

    @Test
    fun scanningInstallsBothLayoutsWithACreateAndAClickHookEachAndTheCarrier() {
        entry.points.scanAll()
        assertTrue(entry.points.statuses().toString(), entry.points.all { it.status == PointStatus.Installed(Locator.NAME) })
        assertEquals(setOf(create(phone), click(phone), create(tablet), click(tablet), carrier), xposed.hooks.map { it.target }.toSet())
    }

    @Test
    fun addsTheRowRightAfterAboutOnThePhoneLayoutAndTheTabletLayout() {
        entry.points.scanAll()
        for ((page, fragment) in listOf<Pair<Class<*>, FakeSettingsPage>>(phone to BiliPreferencesFragment(), tablet to WideBiliPreferencesFragment())) {
            xposed.call(create(page), fragment, null, null)
            assertEquals(listOf<CharSequence>("反馈", "关于哔哩哔哩", "BiliEnhancer", "Advanced"), titles(fragment))
            val added = fragment.category.getPreference(2)
            assertEquals("bilienhancer", added.key)
            assertEquals(false, added.isIconSpaceReserved)
            assertNotNull("fallback intent for when the click hook is missing", added.intent)
        }
    }

    @Test
    fun clickingTheRowWithoutALiveConfigOpensTheModuleAppAndSkipsTheHost() {
        entry.points.scanAll()
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        val row = fragment.category.getPreference(2)
        assertEquals(true, xposed.call(click(phone), fragment, row))
        assertEquals(1, fragment.context.started.size)
        assertEquals(1, moduleApp.opened)
    }

    @Test
    fun clickingTheRowWithALiveConfigOpensTheHostsSettingsActivityInsteadOfTheModuleApp() {
        connected = true
        entry.points.scanAll()
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        assertEquals(true, xposed.call(click(phone), fragment, fragment.category.getPreference(2)))
        assertEquals(1, fragment.context.started.size)
        assertEquals(0, moduleApp.opened)
    }

    @Test
    fun aMissingCarrierPageOpensTheModuleAppEvenWithALiveConfig() {
        connected = true
        entry.points.scanAll(HidingLoader(setOf("com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment")))
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        assertEquals(true, xposed.call(click(phone), fragment, fragment.category.getPreference(2)))
        assertEquals(1, moduleApp.opened)
    }

    @Test
    fun aHostThatRefusesItsOwnActivityFallsBackToTheModuleApp() {
        connected = true
        entry.points.scanAll()
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        fragment.context.failWith = SecurityException("no")
        assertEquals(true, xposed.call(click(phone), fragment, fragment.category.getPreference(2)))
        assertEquals(1, moduleApp.opened)
        assertEquals(
            listOf(
                "settings entry: could not open com.bilibili.app.preferences.BiliPreferencesActivity",
                "settings entry: could not open io.github.bilienhancer.app.SettingsActivity",
            ),
            log.warns,
        )
    }

    @Test
    fun clickingAnyOtherRowGoesToTheHost() {
        entry.points.scanAll()
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        assertEquals(false, xposed.call(click(phone), fragment, fragment.about))
        assertTrue(fragment.context.started.isEmpty())
    }

    @Test
    fun aRefusedStartActivityIsSwallowedAndLogged() {
        entry.points.scanAll()
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        fragment.context.failWith = SecurityException("package not visible")
        assertEquals(true, xposed.call(click(phone), fragment, fragment.category.getPreference(2)))
        assertEquals(listOf("settings entry: could not open io.github.bilienhancer.app.SettingsActivity"), log.warns)
    }

    @Test
    fun aPageWithoutAnAboutRowIsLeftAloneAndWarnedAboutOnce() {
        entry.points.scanAll()
        val fragment = object : BiliPreferencesFragment() {
            override fun onCreatePreferences(bundle: android.os.Bundle?, rootKey: String?) {
                build("some.other.Fragment")
            }
        }
        // The override stands in for a host build whose page has no About row.
        xposed.call(create(phone), fragment, null, null)
        assertEquals(listOf<CharSequence>("反馈", "关于哔哩哔哩", "Advanced"), titles(fragment))
        assertEquals(1, log.warns.size)
    }

    @Test
    fun oneMissingLayoutDoesNotBlockTheOther() {
        entry.points.scanAll(HidingLoader(setOf("com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment")))
        val statuses = entry.points.statuses()
        val wide = "class com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment"
        assertEquals(3, statuses.values.count { it == PointStatus.Installed(Locator.NAME) })
        assertEquals(listOf(PointStatus.NotFound(wide), PointStatus.NotFound(wide)), entry.points.drop(2).take(2).map { it.status })
        assertEquals(setOf(create(phone), click(phone), carrier), xposed.hooks.map { it.target }.toSet())
    }

    @Test
    fun noAndroidxPreferenceMeansNoPointIsInstalled() {
        entry.points.scanAll(HidingLoader(setOf("androidx.preference.Preference")))
        assertTrue(
            entry.points.statuses().toString(),
            entry.points.all { it.status == PointStatus.NotFound("class androidx.preference.Preference") },
        )
        assertTrue(xposed.hooks.isEmpty())
        assertEquals(5, log.warns.size)
    }

    @Test
    fun scanningAgainOnceAndroidxPreferenceIsThereInstallsEveryPointOnce() {
        entry.points.scanAll(HidingLoader(setOf("androidx.preference.Preference")))
        entry.points.scanAll()
        entry.points.scanAll()
        assertTrue(entry.points.all { it.status == PointStatus.Installed(Locator.NAME) })
        assertEquals(5, xposed.hooks.size)
    }

    @Test
    fun everyPointIsHookedByTheScanWhenTheNamesAreGone() {
        val locations = Locations(
            "/host/base.apk", "/module/base.apk",
            entry.points.associate { point ->
                val target = (listOf(create(phone), click(phone), create(tablet), click(tablet), carrier)).single { "${it.declaringClass.name}.${it.name}" in point.id }
                point.id to foundAt(target)
            },
        )
        entry.points.forEach { it.scan(testLoader, locations, simulateRename = true) }
        assertTrue(entry.points.statuses().toString(), entry.points.all { it.status == PointStatus.Installed(Locator.FINGERPRINT) })
        assertEquals(setOf(create(phone), click(phone), create(tablet), click(tablet), carrier), xposed.hooks.map { it.target }.toSet())
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        assertEquals(listOf<CharSequence>("反馈", "关于哔哩哔哩", "BiliEnhancer", "Advanced"), titles(fragment))
    }
}
