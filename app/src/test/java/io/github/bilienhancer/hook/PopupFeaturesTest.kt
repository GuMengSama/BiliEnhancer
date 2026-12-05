package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import com.bilibili.app.dialogmanager.MainDialogManager
import com.bilibili.app.dialogmanager.MainDialogManager.DialogManagerInfo
import com.bilibili.teenagersmode.TeenagersMode
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Outcome
import io.github.bilienhancer.core.MethodRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PopupFeaturesTest {
    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.TEEN_POPUP, Features.HOME_POPUP) }
    private val methods = rig.methodPoints()
    private val teen = TeenagersMode()
    private val showDialogIfNeed = TeenagersMode::class.java.getMethod("showDialogIfNeed", Activity::class.java)
    private val addDialog = MainDialogManager::class.java.getMethod("addDialog", DialogManagerInfo::class.java, Context::class.java)

    @Before
    fun install() {
        MainDialogManager.added.clear()
        methods.scanAll()
    }

    private fun add(key: String) = rig.xposed.call(addDialog, null, DialogManagerInfo(key), null) as Boolean

    private fun status(key: String) = rig.router.featureStatuses(methods.statuses()).first { it.key == key }.status

    @Test
    fun theTeenagerReminderDoesNotComeUpWhenEnabled() {
        assertNull(rig.xposed.call(showDialogIfNeed, teen, null))
        assertEquals(0, teen.shown)
        assertEquals(HookStatus.Active(1), status(Features.TEEN_POPUP))
    }

    @Test
    fun theTeenagerReminderComesUpAgainWhenTheFeatureIsSwitchedOff() {
        rig.disable(Features.TEEN_POPUP)
        rig.xposed.call(showDialogIfNeed, teen, null)
        assertEquals(1, teen.shown)
        assertEquals(HookStatus.Off, status(Features.TEEN_POPUP))
    }

    @Test
    fun theTeenagerFeatureIsUnhookedWhenTheHostHasNoSuchClass() {
        val bare = AdapterRig(registry = Features.all).also { it.enable(Features.TEEN_POPUP) }
        val points = bare.methodPoints()
        points.scanAll(HidingLoader(setOf("com.bilibili.teenagersmode.TeenagersMode")))
        val status = bare.router.featureStatuses(points.statuses()).first { it.key == Features.TEEN_POPUP }.status
        val teen = MethodRef("com.bilibili.teenagersmode.TeenagersMode", "showDialogIfNeed", listOf("android.app.Activity"))
        assertEquals(HookStatus.Unhooked(listOf(teen.id)), status)
    }

    @Test
    fun operationRatingPushAndOtherPromoDialogsAreRefused() {
        val blocked = listOf("op_biz_dialog", "main_rating", "app_review_guide", "push_guide", "fission_act", "bottom_game_reminder", "ad_apk_open")
        for (key in blocked) assertFalse(key, add(key))
        assertTrue(MainDialogManager.added.isEmpty())
        assertEquals(HookStatus.Active(blocked.size), status(Features.HOME_POPUP))
    }

    @Test
    fun everyOtherHomeDialogIsStillQueued() {
        val kept = listOf("login_guide", "storage", "update", "teenager", "teenager_force_mode", "clipboard", "home_tab_ogv_guidance")
        for (key in kept) assertTrue(key, add(key))
        assertEquals(kept, MainDialogManager.added)
        assertEquals(HookStatus.Active(0), status(Features.HOME_POPUP))
    }

    @Test
    fun theBlockedDialogsAreQueuedAgainWhenTheFeatureIsSwitchedOff() {
        rig.disable(Features.HOME_POPUP)
        assertTrue(add("op_biz_dialog"))
        assertEquals(listOf("op_biz_dialog"), MainDialogManager.added)
    }

    @Test
    fun aDialogInfoWithoutAKeyGetterFailsTheFeatureAndTheDialogIsQueuedAsBefore() {
        val ref = rig.router.methodTargets.first { it.name == "addDialog" }
        assertEquals(Outcome.Proceed, rig.router.decide(ref, Call(listOf(Any(), null), Boolean::class.java)))
        assertTrue(status(Features.HOME_POPUP) is HookStatus.Failed)
    }
}
