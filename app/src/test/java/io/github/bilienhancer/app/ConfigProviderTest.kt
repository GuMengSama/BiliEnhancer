package io.github.bilienhancer.app

import android.content.SharedPreferences
import io.github.bilienhancer.core.AccountSetting
import io.github.bilienhancer.core.BoolSetting
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.ChoiceOption
import io.github.bilienhancer.core.Contract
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
    private val extraFlag = BoolSetting("extra_flag", "子开关", "说明", default = true)
    private val account = AccountSetting("account_id", "账号", "说明")
    private val features = listOf(
        Feature("plain", "普通", "s", Category.HOME),
        Feature("tuned", "调节", "s", Category.COMMENTS, setting = level),
        Feature("named", "名称", "s", Category.COMMENTS, setting = names),
        Feature("seen", "可视", "s", Category.MINE, setting = visual),
        Feature("picked", "多选", "s", Category.HOME, setting = multi, extraSettings = listOf(extraFlag, account)),
    )

    private class RecordingPrefs : SharedPreferences {
        val written = LinkedHashMap<String, Any>()
        var committed = 0

        override fun edit(): SharedPreferences.Editor {
            return object : SharedPreferences.Editor {
                override fun putString(key: String, value: String?) = also { written[key] = value!! }
                override fun putInt(key: String, value: Int) = also { written[key] = value }
                override fun putBoolean(key: String, value: Boolean) = also { written[key] = value }
                override fun apply() = error("a refusal would go unnoticed")
                override fun putStringSet(key: String, values: MutableSet<String>?) = this
                override fun putLong(key: String, value: Long) = this
                override fun putFloat(key: String, value: Float) = this
                override fun remove(key: String) = this
                override fun clear() = this
                override fun commit() = true.also { committed++ }
            }
        }

        override fun getAll(): MutableMap<String, *> = written
        override fun getString(key: String, defValue: String?) = written[key] as? String ?: defValue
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
        assertEquals(PutResult(true), put(features, "extra_flag", false) { prefs })
        assertEquals(PutResult(true), put(features, "account_id", "id-123456") { prefs })
        assertEquals(PutResult(true), put(features, "settings_style", 1) { prefs })
        assertEquals(
            mapOf(
                "plain" to true,
                "level" to 5,
                "names" to "a\nb",
                "visual" to "block:vip",
                "multi" to "a,b",
                "extra_flag" to false,
                "account_id" to "id-123456",
                "settings_style" to 1,
            ),
            prefs.written - Contract.KEY_CONFIG_REVISION,
        )
        assertEquals(8, prefs.committed)
    }

    @Test
    fun everySaveHasARevisionOfItsOwnAndARefusedOneLeavesItAlone() {
        val prefs = RecordingPrefs()
        val seen = (1..3).map {
            put(features, "level", it) { prefs }
            prefs.written[Contract.KEY_CONFIG_REVISION] as String
        }
        assertEquals(3, seen.toSet().size)
        put(features, "level", 99) { prefs }
        assertEquals(seen.last(), prefs.written[Contract.KEY_CONFIG_REVISION])
        assertEquals("with the value, in one write", 3, prefs.committed)
    }

    @Test
    fun anUnknownKeyOrABadValueIsRefusedWithoutTouchingThePrefs() {
        var asked = false
        for ((key, value) in listOf(
            "report_request" to "x",
            "plain" to 1,
            "level" to 9,
            "names" to 3,
            "account_id" to "ab",
            "account_id" to "bad id with spaces",
            "status_card" to 2,
        )) {
            val result = put(features, key, value) { asked = true; RecordingPrefs() }
            assertFalse("$key=$value", result.saved)
            assertTrue(result.reason, !result.reason.isNullOrBlank())
        }
        assertFalse("the framework link is not awaited for a refused write", asked)
    }

    @Test
    fun onlyIfUnsetPreservesAStoredAccountIdAndFillsABlankOne() {
        val existing = RecordingPrefs()
        existing.written["account_id"] = "imported-id-1234"
        assertEquals(
            PutResult(false, ALREADY_SET_REASON, "imported-id-1234"),
            put(features, "account_id", "generated-id-567890", onlyIfUnset = true) { existing },
        )
        assertEquals("imported-id-1234", existing.written["account_id"])

        assertEquals(PutResult(true), put(features, "account_id", "replaced-id-5678") { existing })
        assertEquals("replaced-id-5678", existing.written["account_id"])

        val empty = RecordingPrefs()
        assertEquals(PutResult(true), put(features, "account_id", "generated-id-567890", onlyIfUnset = true) { empty })
        assertEquals("generated-id-567890", empty.written["account_id"])

        val blank = RecordingPrefs()
        blank.written["account_id"] = "   "
        assertTrue(put(features, "account_id", "generated-id-567890", onlyIfUnset = true) { blank }.saved)
        assertEquals("generated-id-567890", blank.written["account_id"])
    }
}
