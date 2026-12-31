package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Resources
import com.bilibili.lib.blrouter.BLRouter
import com.bilibili.lib.blrouter.RouteRequest
import com.bilibili.lib.blrouter.RouteResponse
import com.bilibili.lib.homepage.mine.MenuGroup
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.SettingsStyle
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import tv.danmaku.bili.ui.main2.api.AccountMine
import tv.danmaku.bili.ui.main2.mine.HomeUserCenterFragment

class SettingsEntryTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private var connected = false
    private val moduleApp = object : ModuleApp(log) {
        var opened = 0

        override fun openSettings(context: Context): Boolean {
            opened++
            return super.openSettings(context)
        }
    }
    private val inApp = InAppSettings(
        xposed,
        log,
        Features.all,
        Config(Features.all),
        { null },
        ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { it.run() }),
        moduleApp,
        restart = {},
    )
    private val entry = SettingsEntry(
        xposed,
        log,
        inApp,
        moduleApp,
        connected = { connected },
        settingsStyle = { SettingsStyle.HOST },
        appContext = { null },
    )

    private val mineSections = HomeUserCenterFragment::class.java.getDeclaredMethod("Uf", AccountMine::class.java)
    private val blRouterRouteTo = BLRouter::class.java.getDeclaredMethod("routeTo", RouteRequest::class.java, Context::class.java)

    @Before
    fun resetRouterCounter() {
        BLRouter.passthroughCalls = 0
    }

    private fun iconContext(
        pkg: String = Contract.HOST_PACKAGE,
        iconId: Int = 777,
    ): ContextWrapper {
        @Suppress("DEPRECATION")
        val res = object : Resources(null, null, null) {
            override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int =
                if (name == SettingsPoints.MINE_ENTRY_ICON_RES && defType == "drawable" && defPackage == pkg) iconId else 0
        }
        return object : ContextWrapper(null) {
            override fun getPackageName(): String = pkg
            override fun getResources(): Resources = res
        }
    }

    private class RecordingActivity : Activity() {
        val started = ArrayList<Intent>()

        override fun startActivity(intent: Intent?) {
            started.add(intent!!)
        }
    }

    @Test
    fun onlineUfInsertsEntryRightBeforePreferenceWhenAlreadyPresentAndSetsItemFields() {
        entry.points.scanAll()
        val fragment = HomeUserCenterFragment().apply { context = iconContext(iconId = 888) }
        val g1 = MenuGroup(mutableListOf(MenuGroup.Item("历史记录", "activity://history")))
        val g2 = MenuGroup(mutableListOf(MenuGroup.Item("联系客服", "activity://help"), MenuGroup.Item("设置", SettingsPoints.MINE_PREFERENCE_URI)))
        val mine = AccountMine(mutableListOf(g1, g2))

        xposed.call(mineSections, fragment, mine)

        assertEquals(listOf("历史记录"), g1.itemList.map { it.title })
        assertEquals(listOf("联系客服", "BiliEnhancer", "设置"), g2.itemList.map { it.title })
        val added = g2.itemList[1]
        assertEquals(SettingsPoints.MINE_ENTRY_ID, added.id)
        assertEquals("BiliEnhancer", added.title)
        assertEquals(SettingsPoints.MINE_ENTRY_URI, added.uri)
        assertEquals(888, added.iconResId)
        assertEquals(1, added.visible)
        assertEquals(true, added.localDefault)
        assertEquals(true, added.localShow)

        xposed.call(mineSections, fragment, mine)
        assertEquals(listOf("联系客服", "BiliEnhancer", "设置"), g2.itemList.map { it.title })
    }

    @Test
    fun offlineUfNullFallbackInsertsEntryCallsWfAndNotifiesAdapter() {
        entry.points.scanAll()
        val fragment = HomeUserCenterFragment().apply { context = iconContext(iconId = 555) }

        xposed.call(mineSections, fragment, null)

        assertEquals(2, fragment.sections.size)
        assertEquals(listOf("联系客服", "BiliEnhancer", "设置"), fragment.sections[1].itemList.map { it.title })
        assertEquals(555, fragment.sections[1].itemList[1].iconResId)
        assertEquals(listOf(SettingsPoints.MINE_ENTRY_URI), fragment.registeredUris)
        assertEquals(1, fragment.adapter.notifyCount)

        xposed.call(mineSections, fragment, null)
        assertEquals(listOf("联系客服", "BiliEnhancer", "设置"), fragment.sections[1].itemList.map { it.title })
        assertEquals(2, fragment.adapter.notifyCount)
    }

    @Test
    fun blRouterOpensInAppSettingsWhenConnectedAndCarrierIsInstalled() {
        connected = true
        entry.points.scanAll()
        val activity = RecordingActivity()
        val request = RouteRequest(SettingsPoints.MINE_ENTRY_URI)

        val response = xposed.call(blRouterRouteTo, null, request, activity) as RouteResponse

        assertEquals(RouteResponse.Code.OK, response.code)
        assertSame(request, response.request)
        assertEquals(0, BLRouter.passthroughCalls)
        assertEquals(1, activity.started.size)
        assertEquals(0, moduleApp.opened)
    }
}
