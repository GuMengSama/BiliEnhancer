package io.github.bilipure.hook

import androidx.preference.Preference
import com.bilibili.app.preferences.BiliPreferencesActivity.BiliPreferencesFragment
import com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment
import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.RecordingLogger
import io.github.bilipure.fakehost.FakeSettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsEntryTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private var snapshots = 0
    private val entry = SettingsEntry(xposed, log) {
        snapshots++
        Diagnostics("tv.danmaku.bili", "remote", emptyList(), emptyList())
    }

    private val phone = BiliPreferencesFragment::class.java
    private val tablet = WideBiliPreferencesFragment::class.java

    private fun create(page: Class<*>) =
        page.getDeclaredMethod("onCreatePreferences", android.os.Bundle::class.java, String::class.java)

    private fun click(page: Class<*>) = page.getDeclaredMethod("onPreferenceTreeClick", Preference::class.java)

    private fun titles(page: FakeSettingsPage) = (0 until page.category.preferenceCount).map { page.category.getPreference(it).title }

    @Test
    fun installsBothLayoutsWithACreateAndAClickHookEach() {
        val statuses = entry.install(testLoader)
        assertEquals(2, statuses.size)
        assertTrue(statuses.toString(), statuses.all { it.second == AdapterStatus.Installed })
        assertEquals(setOf(create(phone), click(phone), create(tablet), click(tablet)), xposed.hooks.map { it.target }.toSet())
    }

    @Test
    fun addsTheRowRightAfterAboutOnThePhoneLayoutAndTheTabletLayout() {
        entry.install(testLoader)
        for ((page, fragment) in listOf<Pair<Class<*>, FakeSettingsPage>>(phone to BiliPreferencesFragment(), tablet to WideBiliPreferencesFragment())) {
            xposed.call(create(page), fragment, null, null)
            assertEquals(listOf<CharSequence>("反馈", "关于哔哩哔哩", "BiliPure", "Advanced"), titles(fragment))
            val added = fragment.category.getPreference(2)
            assertEquals("bilipure", added.key)
            assertEquals(false, added.isIconSpaceReserved)
            assertNotNull("fallback intent for when the click hook is missing", added.intent)
        }
    }

    @Test
    fun clickingTheRowOpensTheModuleAppAndSkipsTheHost() {
        entry.install(testLoader)
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        val row = fragment.category.getPreference(2)
        assertEquals(true, xposed.call(click(phone), fragment, row))
        assertEquals(1, fragment.context.started.size)
        assertEquals(1, snapshots)
    }

    @Test
    fun clickingAnyOtherRowGoesToTheHost() {
        entry.install(testLoader)
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        assertEquals(false, xposed.call(click(phone), fragment, fragment.about))
        assertTrue(fragment.context.started.isEmpty())
        assertEquals(0, snapshots)
    }

    @Test
    fun aRefusedStartActivityIsSwallowedAndLogged() {
        entry.install(testLoader)
        val fragment = BiliPreferencesFragment()
        xposed.call(create(phone), fragment, null, null)
        fragment.context.failWith = SecurityException("package not visible")
        assertEquals(true, xposed.call(click(phone), fragment, fragment.category.getPreference(2)))
        assertEquals(listOf("settings entry: could not open io.github.bilipure.app.SettingsActivity"), log.warns)
    }

    @Test
    fun aPageWithoutAnAboutRowIsLeftAloneAndWarnedAboutOnce() {
        entry.install(testLoader)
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
        val statuses = SettingsEntry(xposed, log) { Diagnostics("", "", emptyList(), emptyList()) }
            .install(HidingLoader(setOf("com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment")))
            .toMap()
        assertEquals(AdapterStatus.Installed, statuses.getValue("com.bilibili.app.preferences.BiliPreferencesActivity\$BiliPreferencesFragment"))
        assertEquals(
            AdapterStatus.Missing("class com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment"),
            statuses.getValue("com.bilibili.app.preferences.fragment.WideBiliPreferencesFragment"),
        )
    }

    @Test
    fun noAndroidxPreferenceMeansBothLayoutsAreMissing() {
        val statuses = entry.install(HidingLoader(setOf("androidx.preference.Preference")))
        assertTrue(statuses.toString(), statuses.all { it.second == AdapterStatus.Missing("class androidx.preference.Preference") })
        assertTrue(xposed.hooks.isEmpty())
    }
}
