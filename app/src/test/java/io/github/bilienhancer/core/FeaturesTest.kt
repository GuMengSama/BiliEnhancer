package io.github.bilienhancer.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturesTest {
    @Test
    fun keysAreUnique() {
        val keys = Features.all.map { it.key }
        assertEquals(keys.toSet().size, keys.size)
    }

    @Test
    fun everyFeatureHasKeyTitleAndSummary() {
        for (f in Features.all) {
            assertTrue(f.key, f.key.isNotBlank())
            assertTrue(f.key, f.title.isNotBlank())
            assertTrue(f.key, f.summary.isNotBlank())
        }
    }

    /** Settings pages label [Feature.needsRestart] themselves, so a summary that says it too shows it twice. */
    @Test
    fun summariesLeaveRestartToTheFlag() {
        for (f in Features.all) {
            assertFalse(f.key, Regex("冷启动生效|重启生效|冷启动开始生效").containsMatchIn(f.summary))
        }
    }

    @Test
    fun traceIsDeclaredAndOffByDefault() {
        val trace = Features.byKey(Features.TRACE)
        assertNotNull(trace)
        assertFalse(trace!!.defaultOn)
        assertEquals(Category.DEBUG, trace.category)
    }

    @Test
    fun everyFeatureWithASwitchIsOffByDefaultAndAnAlwaysOnOneIsOn() {
        val config = Config(Features.all)
        for (feature in Features.all) {
            assertFalse(feature.key, feature.defaultOn)
            assertEquals(feature.key, feature.alwaysOn, config.isEnabled(feature.key))
        }
        assertEquals(listOf(Features.MINE_PURIFY, Features.SECURITY_DEFEND), Features.all.filter { it.alwaysOn }.map { it.key })
    }

    @Test
    fun theP1FeaturesAreOffByDefaultAndTheirCategoriesSortThemForTheSettingsPage() {
        val expected = mapOf(
            Features.SPLASH_AD to Category.STARTUP,
            Features.TEEN_POPUP to Category.STARTUP,
            Features.UPDATE_CHECK to Category.STARTUP,
            Features.HOME_POPUP to Category.HOME,
        )
        val config = Config(Features.all)
        for ((key, category) in expected) {
            val feature = Features.byKey(key)!!
            assertFalse(key, feature.defaultOn)
            assertEquals(key, category, feature.category)
            assertFalse(key, config.isEnabled(key))
        }
        assertFalse(config.isEnabled(Features.TRACE))
    }

    @Test
    fun noTwoFeaturesHookTheSameHostMethod() {
        val targets = Features.all.flatMap { f -> f.rules.filterIsInstance<Rule.Method>().map { it.target } }
        val duplicates = targets.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertEquals(setOf(PEGASUS_RESPONSE_CTOR), duplicates)
    }

    @Test
    fun usingListsTheFeaturesWithARuleOnThePoint() {
        val teen = Features.byKey(Features.TEEN_POPUP)!!
        val teenPoint = (teen.rules.single() as Rule.Method).target.id
        assertEquals(listOf(teen), Features.using(teenPoint))
        assertEquals(
            listOf(
                Features.byKey(Features.SPLASH_AD)!!,
                Features.byKey(Features.HIDE_GAME_CENTER)!!,
                Features.byKey(Features.STORY_AD)!!,
            ),
            Features.using(AdapterKind.KX.id),
        )
        assertEquals(emptyList<Feature>(), Features.using("not.a.Point.m()"))
    }

    @Test
    fun everyRuleRunsOnAPointWithoutSpaces() {
        for (rule in Features.all.flatMap { it.rules }) {
            assertTrue(rule.point, rule.point.isNotEmpty() && rule.point.none { it.isWhitespace() })
            val expected = if (rule is Rule.Method) rule.target.id else rule.kind.id
            assertEquals(expected, rule.point)
        }
    }

    @Test
    fun aMethodPointIdSpellsOutTheOwnerTheNameAndTheParameters() {
        assertEquals("a.B\$C.m(int,java.lang.String)", MethodRef("a.B\$C", "m", listOf("int", "java.lang.String")).id)
        assertEquals("a.B.m()", MethodRef("a.B", "m").id)
    }

    @Test
    fun theRemoteKeysTheModuleAppWritesAreNotFeatureKeys() {
        val keys = Features.all.map { it.key }
        assertFalse(Contract.KEY_REPORT_REQUEST in keys)
        assertFalse(Contract.KEY_SIMULATE_RENAME in keys)
    }

    @Test
    fun aSettingKeyNeverCollidesWithAFeatureKeyOrAContractKey() {
        val settings = Features.all.mapNotNull { it.setting }
        assertTrue(settings.any { it is IntSetting })
        assertTrue(settings.any { it is LinesSetting })
        assertTrue(settings.any { it is MultiChoiceSetting })
        val taken = Features.all.map { it.key } + listOf(
            Contract.KEY_REPORT_REQUEST, Contract.KEY_SIMULATE_RENAME, Contract.KEY_LOCATIONS,
        )
        val all = settings + Appearance.all
        for (setting in all) assertFalse(setting.key, setting.key in taken)
        assertEquals(all.size, all.map { it.key }.toSet().size)
    }

    @Test
    fun everyNonTraceFeatureHasWellFormedRules() {
        val mossPattern = Regex("^[a-z0-9_.]+\\.[A-Za-z0-9_]+/[A-Za-z0-9_]+$")
        for (feature in Features.all) {
            if (feature.key == Features.TRACE) continue
            assertTrue("${feature.key} has no rules", feature.rules.isNotEmpty())
            for (rule in feature.rules) when (rule) {
                is Rule.Moss -> assertTrue("${feature.key} bad Moss rpc: ${rule.rpc}", mossPattern.matches(rule.rpc))
                is Rule.Rest -> assertTrue("${feature.key} REST path must start with '/': ${rule.path}", rule.path.startsWith("/"))
                is Rule.Kx -> assertTrue("${feature.key} Kx serialName must be non-blank and strip '?': ${rule.serialName}", rule.serialName.isNotBlank() && !rule.serialName.endsWith("?"))
                is Rule.Method -> assertTrue("${feature.key} MethodRef className/name must be non-blank", rule.target.className.isNotBlank() && rule.target.name.isNotBlank())
            }
        }
    }

    @Test
    fun everyCategoryHasADistinctTitle() {
        val titles = Category.entries.map { it.title }
        assertTrue("blank category title: $titles", titles.none { it.isBlank() })
        assertEquals(titles.toString(), titles.size, titles.toSet().size)
    }

    @Test
    fun everyCategoryHasANonBlankSummary() {
        for (category in Category.entries) {
            assertTrue(category.name, category.summary.isNotBlank())
        }
    }

    @Test
    fun everyCategoryGroupHasADistinctNonBlankTitle() {
        val titles = CategoryGroup.entries.map { it.title }
        assertTrue("blank category group title: $titles", titles.none { it.isBlank() })
        assertEquals(titles.toString(), titles.size, titles.toSet().size)
    }

    @Test
    fun everyCategoryHasAtLeastOneRegisteredFeature() {
        val covered = Features.all.map { it.category }.toSet()
        for (category in Category.entries) {
            assertTrue("empty category: ${category.name}", category in covered)
        }
    }

    @Test
    fun readmeListsEveryRegisteredFeatureInFeatureTable() {
        val readme = File("../README.md")
        assertTrue("missing repo README: ${readme.absolutePath}", readme.isFile)
        val text = readme.readText()
        val start = text.indexOf("## 功能")
        assertTrue("README.md is missing '## 功能' section", start >= 0)
        val nextSection = text.indexOf("\n## ", start + 1).let { if (it < 0) text.length else it }
        val featureSection = text.substring(start, nextSection)
        val missing = Features.all.map { it.title }.filterNot { "| $it |" in featureSection }
        assertTrue("README.md '## 功能' table is missing registered feature rows: $missing", missing.isEmpty())
    }
}
