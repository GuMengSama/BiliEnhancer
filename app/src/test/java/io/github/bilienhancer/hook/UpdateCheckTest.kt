package io.github.bilienhancer.hook

import android.app.Activity
import bolts.Task
import io.github.bilienhancer.core.Features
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
    private val checkInStartup = UpdateHelper::class.java.getMethod("checkUpdateInStartup", Activity::class.java, IUpdater::class.java)
    private val existingForceUpdate = UpdateHelper::class.java.getMethod("getExistingForceUpdate", Activity::class.java)

    @Before
    fun install() {
        UpdateHelper.reset()
        rig.methodPoints().scanAll()
    }

    @Test
    fun theStartupCheckIsBlockedButTheManualCheckIsNotHooked() {
        assertNull(rig.xposed.call(checkInStartup, null, null, null))
        assertEquals(0, UpdateHelper.startupChecks)
        assertTrue(rig.xposed.hooks.none { it.target.name == "checkUpdateAndShowDialog" })
    }

    @Test
    fun theCachedForceUpdateLookupFailsLikeAnEmptyCacheAndDoesNotLookUp() {
        val task = rig.xposed.call(existingForceUpdate, null, null) as Task<*>
        assertNull(task.result)
        assertTrue(task.error.toString(), task.error is FileNotFoundException)
        assertEquals(0, UpdateHelper.cacheLookups)
    }
}
