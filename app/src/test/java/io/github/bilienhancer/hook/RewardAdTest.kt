package io.github.bilienhancer.hook

import com.bilibili.ad.reward.RewardAdDisplay
import com.bilibili.ad.reward.RewardAdDisplayHostProfile
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RewardAdTest {
    private val rig = AdapterRig(registry = Features.all.filter { it.webProcess })
    private val points = rig.methodPoints().also { it.scanAll() }
    private val attach = RewardAdDisplay::class.java.getMethod("attach", android.os.Bundle::class.java)

    private fun status() = rig.router.featureStatuses(points.statuses()).first { it.key == Features.REWARD_AD }.status

    private fun attach(profile: RewardAdDisplayHostProfile, grantFails: Boolean = false): List<String> {
        val display = RewardAdDisplay(profile, grantFails)
        rig.xposed.call(attach, display, null)
        return display.events
    }

    @Test
    fun aFullscreenAdIsGrantedAsAFinishedCountdownAndClosedRightAfterItAttaches() {
        rig.enable(Features.REWARD_AD)
        assertEquals(
            listOf("attach", "grant countdown NATURAL_COMPLETION", "close"),
            attach(RewardAdDisplayHostProfile.FULLSCREEN_LEGACY),
        )
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun anEmbeddedAdIsGrantedButLeftOpenSoItsHostKeepsTheReward() {
        rig.enable(Features.REWARD_AD)
        assertEquals(listOf("attach", "grant countdown NATURAL_COMPLETION"), attach(RewardAdDisplayHostProfile.EMBEDDED))
    }

    @Test
    fun aGrantThatThrowsFailsTheFeatureAndNeverReachesTheHost() {
        rig.enable(Features.REWARD_AD)
        assertEquals(listOf("attach"), attach(RewardAdDisplayHostProfile.FULLSCREEN_LEGACY, grantFails = true))
        assertTrue(status() is HookStatus.Failed)
        assertEquals(listOf("attach"), attach(RewardAdDisplayHostProfile.FULLSCREEN_LEGACY))
    }
}
