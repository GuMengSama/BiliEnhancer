package io.github.bilienhancer.app

import io.github.bilienhancer.core.Features
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingRestartTest {
    private val live = Features.all.first { !it.needsRestart && !it.alwaysOn }
    private val first = Features.all.first { it.needsRestart && !it.alwaysOn }

    private fun baseline(on: Boolean) = restartBaseline(Features.all) { on }

    @Test
    fun aFlippedFeatureIsPendingAndFlippingItBackClearsIt() {
        val base = baseline(true)
        assertEquals(setOf(first.key), pendingRestart(Features.all, base) { it.key != first.key })
        assertTrue(pendingRestart(Features.all, base) { true }.isEmpty())
    }

    @Test
    fun featuresThatApplyLiveNeverBecomePending() {
        val base = baseline(true)
        assertTrue(pendingRestart(Features.all, base) { it.key != live.key }.none { it == live.key })
    }

    @Test
    fun aFeatureMissingFromTheBaselineIsNotPending() {
        assertTrue(pendingRestart(Features.all, null) { false }.isEmpty())
        assertTrue(pendingRestart(Features.all, emptyMap()) { false }.isEmpty())
    }
}
