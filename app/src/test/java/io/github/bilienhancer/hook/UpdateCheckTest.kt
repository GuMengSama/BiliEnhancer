package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import bolts.Task
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.danmaku.bili.update.api.UpdateHelper
import tv.danmaku.bili.update.api.updater.IUpdater

class UpdateCheckTest {
    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.UPDATE_CHECK) }
    private val methods = rig.methodPoints()
    private val checkInStartup = UpdateHelper::class.java.getMethod("checkUpdateInStartup", Activity::class.java, IUpdater::class.java)
    private val existingForceUpdate = UpdateHelper::class.java.getMethod("getExistingForceUpdate", Activity::class.java)
    private val manualCheck = UpdateHelper::class.java.getMethod("checkUpdateAndShowDialog", Context::class.java, IUpdater::class.java)

    @Before
    fun install() {
        UpdateHelper.reset()
        methods.scanAll()
    }

    @Test
    fun theStartupCheckDoesNotRunWhenEnabled() {
        assertNull(rig.xposed.call(checkInStartup, null, null, null))
        assertEquals(0, UpdateHelper.startupChecks)
    }

    @Test
    fun theCachedForceUpdateLookupFailsLikeAnEmptyCacheAndDoesNotLookUp() {
        val task = rig.xposed.call(existingForceUpdate, null, null) as Task<*>
        assertNull(task.result)
        assertTrue(task.error.toString(), task.error is FileNotFoundException)
        assertEquals(0, UpdateHelper.cacheLookups)
    }

    @Test
    fun theManualCheckIsNotHookedAndStillRuns() {
        assertTrue(rig.xposed.hooks.none { it.target.name == "checkUpdateAndShowDialog" })
        assertTrue(methods.all { it.status == PointStatus.Installed(Locator.NAME) })
        UpdateHelper.checkUpdateAndShowDialog(null, null)
        assertEquals(1, UpdateHelper.manualChecks)
    }

    @Test
    fun bothChecksRunAgainWhenTheFeatureIsSwitchedOff() {
        rig.disable(Features.UPDATE_CHECK)
        rig.xposed.call(checkInStartup, null, null, null)
        val task = rig.xposed.call(existingForceUpdate, null, null) as Task<*>
        assertEquals(1, UpdateHelper.startupChecks)
        assertEquals(1, UpdateHelper.cacheLookups)
        assertEquals("cached-force-update", task.result)
    }

    @Test
    fun theFeatureCountsHitsAndLogsTheFirstOne() {
        rig.xposed.call(checkInStartup, null, null, null)
        rig.xposed.call(existingForceUpdate, null, null)
        val status = rig.router.featureStatuses(methods.statuses()).first { it.key == Features.UPDATE_CHECK }.status
        assertEquals(HookStatus.Active(2), status)
        assertEquals(
            listOf("hit feature=update_check route=tv.danmaku.bili.update.api.UpdateHelper.checkUpdateInStartup"),
            rig.routeLog,
        )
    }
}
