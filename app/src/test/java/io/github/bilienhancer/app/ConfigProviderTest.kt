package io.github.bilienhancer.app

import android.content.SharedPreferences
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.IntSetting
import io.github.bilienhancer.core.LinesSetting
import io.github.bilienhancer.core.MultiChoiceSetting
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.VisualSetting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigProviderTest {
    private val level = IntSetting("level", "等级", 1..6, 3) { "Lv$it" }
    private val names = LinesSetting("names", "名称", "每行一个")
    private val visual = VisualSetting("visual", "画布") { it }
    private val multi = MultiChoiceSetting("multi", "多选", listOf(ChoiceOption("a", "甲"), ChoiceOption("b", "乙")))
    private val features = listOf(
        Feature("plain", "普通", "s", Category.HOME),
        Feature("tuned", "调节", "s", Category.COMMENTS, setting = level),
        Feature("named", "名称", "s", Category.COMMENTS, setting = names),
        Feature("seen", "可视", "s", Category.MINE, setting = visual),
        Feature("picked", "多选", "s", Category.HOME, setting = multi),
    )

    private class RecordingPrefs : SharedPreferences {
        val written = LinkedHashMap<String, Any>()
        var applied = 0
        var failing: RuntimeException? = null

        override fun edit(): SharedPreferences.Editor {
            failing?.let { throw it }
            return object : SharedPreferences.Editor {
                override fun putString(key: String, value: String?) = also { written[key] = value!! }
                override fun putInt(key: String, value: Int) = also { written[key] = value }
                override fun putBoolean(key: String, value: Boolean) = also { written[key] = value }
                override fun apply() { applied++ }
                override fun putStringSet(key: String, values: MutableSet<String>?) = this
                override fun putLong(key: String, value: Long) = this
                override fun putFloat(key: String, value: Float) = this
                override fun remove(key: String) = this
                override fun clear() = this
                override fun commit() = true
            }
        }

        override fun getAll(): MutableMap<String, *> = written
        override fun getString(key: String, defValue: String?) = defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = defValue
        override fun getLong(key: String, defValue: Long) = defValue
        override fun getFloat(key: String, defValue: Float) = defValue
        override fun getBoolean(key: String, defValue: Boolean) = defValue
        override fun contains(key: String) = key in written
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
    }

    @Test
    fun savesEachKindOfValueUnderItsKey() {
        val prefs = RecordingPrefs()
        assertEquals(PutResult(true), put(features, "plain", true) { prefs })
        assertEquals(PutResult(true), put(features, "level", 5) { prefs })
        assertEquals(PutResult(true), put(features, "names", "a\nb") { prefs })
        assertEquals(PutResult(true), put(features, "visual", "block:vip") { prefs })
        assertEquals(PutResult(true), put(features, "multi", "a,b") { prefs })
        assertEquals(PutResult(true), put(features, "settings_style", 1) { prefs })
        assertEquals(
            mapOf("plain" to true, "level" to 5, "names" to "a\nb", "visual" to "block:vip", "multi" to "a,b", "settings_style" to 1),
            prefs.written,
        )
        assertEquals(6, prefs.applied)
    }

    @Test
    fun anUnknownKeyOrABadValueIsRefusedWithoutTouchingThePrefs() {
        var asked = false
        for ((key, value) in listOf("report_request" to "x", "plain" to 1, "level" to 9, "names" to 3, "status_card" to 2)) {
            val result = put(features, key, value) { asked = true; RecordingPrefs() }
            assertFalse("$key=$value", result.saved)
            assertTrue(result.reason, !result.reason.isNullOrBlank())
        }
        assertFalse("the framework link is not awaited for a refused write", asked)
    }

    @Test
    fun noFrameworkLinkIsRefusedWithAReason() {
        assertEquals(PutResult(false, "框架未连接"), put(features, "plain", true) { null })
    }

    @Test
    fun aPrefsFailureIsReportedNotThrown() {
        val prefs = RecordingPrefs().apply { failing = IllegalStateException("binder died") }
        assertEquals(PutResult(false, "binder died"), put(features, "plain", true) { prefs })
    }
}
