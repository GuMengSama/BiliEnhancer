package io.github.bilienhancer.app

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.SettingsPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luckypray.dexkit.query.FindMethod

class FingerprintsTest {
    private val hookPointIds: Set<String> =
        AdapterKind.entries.filter { it != AdapterKind.METHOD }.map { it.id }.toSet() +
            Features.all.flatMap { it.rules }.filterIsInstance<Rule.Method>().map { it.point } +
            SettingsPoints.FRAGMENTS.flatMap { listOf(SettingsPoints.create(it).id, SettingsPoints.click(it).id) }

    @Test
    fun everyFingerprintIsKeyedByARealHookPointId() {
        assertEquals(emptySet<String>(), Fingerprints.all.keys - hookPointIds)
    }

    @Test
    fun everyBilibiliOwnedHookPointHasOneAndTheLibraryOnesDoNot() {
        assertEquals(hookPointIds - setOf(AdapterKind.REST.id, AdapterKind.KX.id), Fingerprints.all.keys)
    }

    @Test
    fun everyFingerprintSerializesToADistinctQuery() {
        val keys = Fingerprints.all.mapValues { (_, fingerprint) -> FindMethod.create().apply(fingerprint).hashKey() }
        assertTrue(keys.toString(), keys.values.all { it.isNotEmpty() })
        assertEquals(keys.toString(), keys.size, keys.values.toSet().size)
    }
}
