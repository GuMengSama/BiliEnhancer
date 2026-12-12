package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturesTest {
    @Test
    fun preferenceKeysDoNotCollideAcrossFeaturesSettingsAndRemoteCommands() {
        val settings = Features.all.mapNotNull { it.setting } + Appearance.all
        val keys = Features.all.map { it.key } + settings.map { it.key } + listOf(
            Contract.KEY_REPORT_REQUEST, Contract.KEY_SIMULATE_RENAME, Contract.KEY_LOCATIONS,
        )
        val duplicates = keys.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue("Duplicate preference keys: $duplicates", duplicates.isEmpty())
    }

    @Test
    fun everyFeatureWithASwitchIsOffByDefaultAndAnAlwaysOnOneIsOn() {
        val config = Config(Features.all)
        for (feature in Features.all) {
            assertFalse(feature.key, feature.defaultOn)
            assertEquals(feature.key, feature.alwaysOn, config.isEnabled(feature.key))
        }
        config.reload(flags(Features.MINE_PURIFY to false, Features.SECURITY_DEFEND to false))
        val enabled = Features.all.map { it.key }.filter(config::isEnabled)
        assertEquals(setOf(Features.MINE_PURIFY, Features.SECURITY_DEFEND), enabled.toSet())
    }

    @Test
    fun usingListsTheFeaturesWithARuleOnThePoint() {
        val teen = Features.byKey(Features.TEEN_POPUP)!!
        val teenPoint = (teen.rules.single() as Rule.Method).target.id
        assertEquals(listOf(teen), Features.using(teenPoint))
        val shared = Features.using(AdapterKind.KX.id)
        assertTrue(shared.containsAll(listOf(splashAd, storyAd)))
        assertFalse(teen in shared)
        assertEquals(emptyList<Feature>(), Features.using("not.a.Point.m()"))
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
}
