package io.github.bilienhancer.core

import android.content.SharedPreferences
import io.github.bilienhancer.app.put
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class ConfigFileTest {
    private val level = IntSetting("level", "等级", 1..6, 3) { "Lv$it" }
    private val names = LinesSetting("names", "名称", "每行一个")
    private val flag = BoolSetting("flag", "子开关", default = true)
    private val account = AccountSetting("account", "账号", "说明")
    private val features = listOf(
        Feature("plain", "普通", category = Category.HOME),
        Feature("tuned", "调节", category = Category.COMMENTS, setting = level, extraSettings = listOf(names, flag, account)),
    )

    private fun read(text: String, features: List<Feature> = this.features) =
        (ConfigFile.decode(features, text) as ConfigRead.Read).import

    private fun file(settings: String, version: Int = 1) =
        """{"format":"bilienhancer-config","version":$version,"settings":{$settings}}"""

    /** The preferences after the module app imports over [stored]. */
    private fun apply(import: ConfigImport, stored: Map<String, Any>): Map<String, Any> {
        val result = stored.toMutableMap()
        val editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { self, method, args ->
            if (method.name == "remove") result.remove(args[0]) else result[args[0] as String] = args[1]
            self
        } as SharedPreferences.Editor
        editor.put(import)
        return result
    }

    @Test
    fun importingAnExportRestoresWhatWasStoredAndResetsTheRest() {
        val exported = mapOf("plain" to true, "level" to 5, "names" to "a\n/\\d+\"/", "settings_style" to 1)
        val import = read(ConfigFile.encode(features, exported))
        assertEquals(0, import.skipped)
        val before = mapOf("plain" to false, "tuned" to true, "flag" to false, "account" to "mine", "locations" to "x")
        assertEquals(exported + mapOf("account" to "mine", "locations" to "x"), apply(import, before) - Contract.KEY_CONFIG_REVISION)
    }

    @Test
    fun everyRealFeatureSurvivesARoundTrip() {
        val stored = Features.all.filterNot { it.alwaysOn }.associate { it.key to !it.defaultOn }
        val import = read(ConfigFile.encode(Features.all, stored), Features.all)
        assertEquals(stored, apply(import, emptyMap()) - Contract.KEY_CONFIG_REVISION)
        assertEquals(stored.size, import.changes(emptyMap<String, Any>()))
        assertEquals(0, import.changes(stored))
    }

    @Test
    fun thePrivateIdIsNeitherExportedNorImported() {
        val text = ConfigFile.encode(features, mapOf("account" to "secret-private-id", "report_request" to "nonce"))
        assertFalse("account" in text || "secret" in text || "nonce" in text)
        val import = read(file(""""account":"someone-elses-private-id""""))
        assertTrue(import.entries.isEmpty())
        assertEquals(1, import.skipped)
    }

    @Test
    fun entriesThisVersionCannotUseAreSkippedAndMissingOnesAreLeftAlone() {
        val import = read(file(""""plain":"yes","level":9,"gone":true,"flag":false"""))
        assertEquals(3, import.skipped)
        assertEquals(mapOf("level" to 4, "flag" to false), apply(import, mapOf("level" to 4)) - Contract.KEY_CONFIG_REVISION)
    }

    @Test
    fun aDefaultStoredExplicitlyIsNotAChange() {
        assertEquals(0, read(file(""""plain":null,"level":null,"flag":true""")).changes(mapOf("plain" to false, "level" to 3)))
    }

    @Test
    fun otherFilesAreRefused() {
        for (text in listOf("", "PK", "[]", "{}", """{"format":"x","settings":{}}""", file("", version = 2), file("").replace("1", "1.9"), file("").replace("1", "\"1\""))) {
            assertTrue(text, ConfigFile.decode(features, text) is ConfigRead.Refused)
        }
    }

    @Test
    fun choicesThatNameNothingKnownAreSkipped() {
        val options = listOf(ChoiceOption("a", "甲"), ChoiceOption("b", "乙"))
        val modes = ModesSetting("modes", "模式", options, listOf(ChoiceOption("on", "开"), ChoiceOption("off", "关")), mapOf("a" to "on", "b" to "off"))
        val features = listOf(
            Feature("always", "常开", category = Category.HOME, alwaysOn = true, setting = modes, extraSettings = listOf(MultiChoiceSetting("multi", "多选", options))),
        )
        assertEquals(2, read(file(""""modes":"garbage","multi":"z""""), features).skipped)
        assertEquals(mapOf("modes" to "b=on", "multi" to ""), apply(read(file(""""modes":"b=on","multi":"""""), features), emptyMap()) - Contract.KEY_CONFIG_REVISION)
        assertEquals(0, read(file(""""modes":"a=on,b=off""""), features).changes(emptyMap<String, Any>()))
        assertEquals(setOf("modes", "multi", "settings_style", "status_card"), read(ConfigFile.encode(features, emptyMap<String, Any>()), features).entries.keys)
    }

    private fun newServers(settings: Map<String, Any>, stored: Map<String, Any>) = read(
        JSONObject().put("format", "bilienhancer-config").put("version", 1).put("settings", JSONObject(settings)).toString(),
        Features.all,
    ).newCredentialServers(stored)

    @Test
    fun namesEveryServerTheAccountKeyWouldNewlyReach() {
        val key = regionCredential.key
        val unlock = Features.REGION_UNLOCK
        val evil = "https://evil.example"
        val mine = "https://mine.example"
        for (server in Region.entries.map { it.server.key }) {
            val stored = mapOf(unlock to true, key to true, server to mine)
            assertEquals(listOf(evil), newServers(mapOf(key to true, server to evil), emptyMap()))
            assertEquals(listOf(evil), newServers(mapOf(server to evil), stored))
            assertEquals(listOf(mine), newServers(mapOf(key to true), stored - key))
            assertEquals(listOf(mine), newServers(mapOf(unlock to true), stored - unlock))
            assertEquals(emptyList<String>(), newServers(mapOf(server to evil), emptyMap()))
            assertEquals(emptyList<String>(), newServers(stored, stored))
            assertEquals(emptyList<String>(), newServers(mapOf("trace" to true), stored - unlock))
            assertEquals(emptyList<String>(), newServers(mapOf(key to false, server to evil), stored))
        }
        assertEquals(emptyList<String>(), newServers(mapOf(key to true), emptyMap()))
    }
}
