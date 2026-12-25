package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturesTest {
    @Test
    fun preferenceKeysDoNotCollideAcrossFeaturesSettingsAndRemoteCommands() {
        val settings = Features.all.flatMap { it.allSettings } + Appearance.all
        val keys = Features.all.map { it.key } + settings.map { it.key } + listOf(
            Contract.KEY_REPORT_REQUEST, Contract.KEY_SIMULATE_RENAME, Contract.KEY_LOCATIONS,
        )
        val duplicates = keys.groupingBy { it }.eachCount().filterValues { it > 1 }
        assertTrue("Duplicate preference keys: $duplicates", duplicates.isEmpty())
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
    fun aCategoryWithTopicsPutsEveryRowOnOneOfItsTitledCardsAndUsesThemAll() {
        for (section in sections(Features.all)) {
            val topics = Topic.entries.filter { it.category == section.category }
            assertEquals(section.title, topics.ifEmpty { listOf(null) }, section.cards.map { it.topic })
        }
    }
}
