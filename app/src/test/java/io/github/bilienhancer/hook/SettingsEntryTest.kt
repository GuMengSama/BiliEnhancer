package io.github.bilienhancer.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Resources
import android.view.View
import com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment
import com.bilibili.lib.blrouter.BLRouter
import com.bilibili.lib.blrouter.RouteRequest
import com.bilibili.lib.blrouter.RouteResponse
import com.bilibili.lib.homepage.mine.MenuGroup
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.SettingsStyle
import io.github.bilienhancer.core.foundAt
import io.github.bilienhancer.fakehost.FakeSettingsPage
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.danmaku.bili.ui.main2.api.AccountMine
import tv.danmaku.bili.ui.main2.basic.BaseMainFrameFragment
import tv.danmaku.bili.ui.main2.mine.HomeUserCenterFragment

class SettingsEntryTest {
    private val xposed = FakeXposed()
    private val log = RecordingLogger()
    private var connected = false
    private var style = SettingsStyle.HOST
    private var fallbackAppContext: Context? = null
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
    )
    private val entry = SettingsEntry(
        xposed,
        log,
        inApp,
        moduleApp,
        connected = { connected },
        settingsStyle = { style },
        appContext = { fallbackAppContext },
        viewContext = { (it as? FakeView)?.viewContext ?: it.context },
        findView = { root, id -> (root as? FakeView)?.child(id) ?: root.findViewById(id) },
    )

    private val mineSections = HomeUserCenterFragment::class.java.getDeclaredMethod("Uf", AccountMine::class.java)
    private val blRouterRouteTo = BLRouter::class.java.getDeclaredMethod("routeTo", RouteRequest::class.java, Context::class.java)
    private val carrier = WatermarkSettingsPrefFragment::class.java.getDeclaredMethod("onCreatePreferences", android.os.Bundle::class.java, String::class.java)
    private val mainFrameViewCreated = BaseMainFrameFragment::class.java.getDeclaredMethod("onViewCreated", View::class.java, android.os.Bundle::class.java)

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

    private fun avatarRoot(
        rootContext: Context,
        avatar: View? = null,
        avatarId: Int = 42,
        expectedPackage: String = Contract.HOST_PACKAGE,
    ): FakeView {
        @Suppress("DEPRECATION")
        val res = object : Resources(null, null, null) {
            override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int =
                if (name == SettingsPoints.AVATAR_LAYOUT_ID && defType == "id" && defPackage == expectedPackage) avatarId else 0
        }
        val children = if (avatar != null && avatarId != 0) mapOf(avatarId to avatar) else emptyMap()
        return FakeView(rootContext, res, children)
    }

    private fun hostContext(pkg: String = Contract.HOST_PACKAGE): ContextWrapper =
        object : ContextWrapper(null) {
            override fun getPackageName(): String = pkg
        }

    private class FakeView(
        val viewContext: Context,
        private val viewResources: Resources? = null,
        private val children: Map<Int, View> = emptyMap(),
    ) : View(viewContext) {
        private var longClickListener: OnLongClickListener? = null

        override fun getResources(): Resources? = viewResources

        fun child(id: Int): View? = children[id]

        override fun setOnLongClickListener(l: OnLongClickListener?) {
            longClickListener = l
        }

        override fun performLongClick(): Boolean = longClickListener?.onLongClick(this) ?: false
    }

    private class RecordingActivity(var failWith: RuntimeException? = null) : Activity() {
        val started = ArrayList<Intent>()

        override fun startActivity(intent: Intent?) {
            failWith?.let { throw it }
            started.add(intent!!)
        }
    }

    @Test
    fun hasFourPointsForMineSectionsRouterCarrierAndAvatarNamedByTheirMethodIds() {
        assertEquals(
            listOf(
                "tv.danmaku.bili.ui.main2.mine.HomeUserCenterFragment.Uf(tv.danmaku.bili.ui.main2.api.AccountMine)",
                "com.bilibili.lib.blrouter.BLRouter.routeTo(com.bilibili.lib.blrouter.RouteRequest,android.content.Context)",
                "com.bilibili.app.preferences.fragment.WatermarkSettingsPrefFragment.onCreatePreferences(android.os.Bundle,java.lang.String)",
                "tv.danmaku.bili.ui.main2.basic.BaseMainFrameFragment.onViewCreated(android.view.View,android.os.Bundle)",
            ),
            entry.points.map { it.id },
        )
    }

    @Test
    fun scanningInstallsMineRouterCarrierAndAvatarHooks() {
        entry.points.scanAll()
        assertTrue(entry.points.statuses().toString(), entry.points.all { it.status == PointStatus.Installed(Locator.NAME) })
        assertEquals(
            setOf(mineSections, blRouterRouteTo, carrier, mainFrameViewCreated),
            xposed.hooks.map { it.target }.toSet(),
        )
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
    fun onlineUfPlacesEntryRightBeforeSettingsWhenHostAppendsSettingsAfterward() {
        entry.points.scanAll()
        val fragment = HomeUserCenterFragment()
        val g1 = MenuGroup(mutableListOf(MenuGroup.Item("历史记录", "activity://history")))
        val g2 = MenuGroup(mutableListOf(MenuGroup.Item("联系客服", "activity://help")))
        val mine = AccountMine(mutableListOf(g1, g2))

        xposed.call(mineSections, fragment, mine)

        assertEquals(listOf("联系客服", "BiliEnhancer", "设置"), g2.itemList.map { it.title })
        assertEquals(0, g2.itemList[1].iconResId)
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
    fun offlineUfSkipsDuplicateInsertionAndNotifyWhenEntryAlreadyInSections() {
        entry.points.scanAll()
        val fragment = object : HomeUserCenterFragment() {
            override fun Uf(accountMine: AccountMine?) {
                if (sections.isEmpty()) super.Uf(accountMine)
            }
        }

        xposed.call(mineSections, fragment, null)
        assertEquals(1, fragment.adapter.notifyCount)

        xposed.call(mineSections, fragment, null)
        assertEquals(listOf("联系客服", "BiliEnhancer", "设置"), fragment.sections[1].itemList.map { it.title })
        assertEquals(1, fragment.adapter.notifyCount)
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

    @Test
    fun blRouterFallsBackToModuleAppWhenDisconnected() {
        entry.points.scanAll()
        val activity = RecordingActivity()
        val request = RouteRequest(SettingsPoints.MINE_ENTRY_URI)

        val response = xposed.call(blRouterRouteTo, null, request, activity) as RouteResponse

        assertEquals(RouteResponse.Code.OK, response.code)
        assertEquals(0, BLRouter.passthroughCalls)
        assertEquals(1, activity.started.size)
        assertEquals(1, moduleApp.opened)
    }

    @Test
    fun blRouterOpensTheModuleAppsSettingsWhenTheStyleIsApp() {
        connected = true
        style = SettingsStyle.APP
        entry.points.scanAll()
        val activity = RecordingActivity()

        val response = xposed.call(blRouterRouteTo, null, RouteRequest(SettingsPoints.MINE_ENTRY_URI), activity) as RouteResponse

        assertEquals(RouteResponse.Code.OK, response.code)
        assertEquals(1, moduleApp.opened)
        assertEquals(1, activity.started.size)
        assertTrue(log.warns.toString(), log.warns.isEmpty())
    }

    @Test
    fun hostSettingsLinkOpensInAppSettingsEvenWhenTheStyleIsApp() {
        connected = true
        style = SettingsStyle.APP
        entry.points.scanAll()
        val activity = RecordingActivity()

        val response = xposed.call(blRouterRouteTo, null, RouteRequest(SettingsPoints.HOST_SETTINGS_LINK), activity) as RouteResponse

        assertEquals(RouteResponse.Code.OK, response.code)
        assertEquals(0, BLRouter.passthroughCalls)
        assertEquals(1, activity.started.size)
        assertEquals(0, moduleApp.opened)
    }

    @Test
    fun blRouterFallsBackToModuleAppWhenCarrierIsMissing() {
        connected = true
        entry.points.scanAll(HidingLoader(setOf(SettingsPoints.CARRIER_FRAGMENT)))
        val activity = RecordingActivity()
        val request = RouteRequest(SettingsPoints.MINE_ENTRY_URI)

        val response = xposed.call(blRouterRouteTo, null, request, activity) as RouteResponse

        assertEquals(RouteResponse.Code.OK, response.code)
        assertEquals(1, activity.started.size)
        assertEquals(1, moduleApp.opened)
    }

    @Test
    fun blRouterFallsBackToModuleAppWhenHostRefusesItsActivity() {
        connected = true
        entry.points.scanAll()
        val activity = RecordingActivity(failWith = SecurityException("no"))
        val request = RouteRequest(SettingsPoints.MINE_ENTRY_URI)

        val response = xposed.call(blRouterRouteTo, null, request, activity) as RouteResponse

        assertEquals(RouteResponse.Code.OK, response.code)
        assertEquals(1, moduleApp.opened)
        assertEquals(
            listOf(
                "settings entry: could not open com.bilibili.app.preferences.BiliPreferencesActivity",
                "settings entry: could not open io.github.bilienhancer.app.SettingsActivity",
            ),
            log.warns,
        )
    }

    @Test
    fun blRouterUsesAppContextFallbackWhenContextArgIsNull() {
        connected = true
        val appCtx = FakeSettingsPage.RecordingContext()
        fallbackAppContext = appCtx
        entry.points.scanAll()
        val request = RouteRequest(SettingsPoints.MINE_ENTRY_URI)

        val response = xposed.call(blRouterRouteTo, null, request, null) as RouteResponse

        assertEquals(RouteResponse.Code.OK, response.code)
        assertEquals(1, appCtx.started.size)
        assertEquals(0, moduleApp.opened)
    }

    @Test
    fun blRouterPassesUnrelatedUrisThroughToHost() {
        connected = true
        entry.points.scanAll()
        val activity = RecordingActivity()
        val request = RouteRequest(SettingsPoints.MINE_PREFERENCE_URI)

        val response = xposed.call(blRouterRouteTo, null, request, activity) as RouteResponse

        assertEquals(RouteResponse.Code.NOT_FOUND, response.code)
        assertEquals(1, BLRouter.passthroughCalls)
        assertTrue(activity.started.isEmpty())
        assertEquals(0, moduleApp.opened)
    }

    @Test
    fun missingMenuClassDoesNotBlockRouterCarrierOrAvatarPoints() {
        entry.points.scanAll(HidingLoader(setOf(SettingsPoints.MENU_GROUP)))
        assertEquals(PointStatus.NotFound("class ${SettingsPoints.MENU_GROUP}"), entry.points[0].status)
        assertEquals(
            listOf(
                PointStatus.Installed(Locator.NAME),
                PointStatus.Installed(Locator.NAME),
                PointStatus.Installed(Locator.NAME),
            ),
            entry.points.drop(1).map { it.status },
        )
        assertEquals(setOf(blRouterRouteTo, carrier, mainFrameViewCreated), xposed.hooks.map { it.target }.toSet())
    }

    @Test
    fun noAndroidxPreferenceStillInstallsMineRouterAndAvatarAndFallsBackToModuleApp() {
        connected = true
        entry.points.scanAll(HidingLoader(setOf("androidx.preference.Preference")))
        assertEquals(PointStatus.Installed(Locator.NAME), entry.points[0].status)
        assertEquals(PointStatus.Installed(Locator.NAME), entry.points[1].status)
        assertEquals(PointStatus.NotFound("class androidx.preference.Preference"), entry.points[2].status)
        assertEquals(PointStatus.Installed(Locator.NAME), entry.points[3].status)
        assertEquals(setOf(mineSections, blRouterRouteTo, mainFrameViewCreated), xposed.hooks.map { it.target }.toSet())

        val activity = RecordingActivity()
        val fragment = BaseMainFrameFragment().also { it.activity = activity }
        val avatar = FakeView(hostContext())
        xposed.call(mainFrameViewCreated, fragment, avatarRoot(hostContext(), avatar), null)
        assertTrue(avatar.performLongClick())
        assertEquals(1, moduleApp.opened)
        assertEquals(1, activity.started.size)
    }

    @Test
    fun scanningAgainOnceAndroidxPreferenceIsThereInstallsEveryPointOnce() {
        entry.points.scanAll(HidingLoader(setOf("androidx.preference.Preference")))
        entry.points.scanAll()
        entry.points.scanAll()
        assertTrue(entry.points.all { it.status == PointStatus.Installed(Locator.NAME) })
        assertEquals(4, xposed.hooks.size)
    }

    @Test
    fun everyPointIsHookedByTheScanWhenTheNamesAreGone() {
        val targets = listOf(mineSections, blRouterRouteTo, carrier, mainFrameViewCreated)
        val locations = Locations(
            "/host/base.apk",
            "/module/base.apk",
            entry.points.associate { point ->
                val target = targets.single { "${it.declaringClass.name}.${it.name}" in point.id }
                point.id to foundAt(target)
            },
        )
        entry.points.forEach { it.scan(testLoader, locations, simulateRename = true) }
        assertTrue(entry.points.statuses().toString(), entry.points.all { it.status == PointStatus.Installed(Locator.FINGERPRINT) })
        assertEquals(targets.toSet(), xposed.hooks.map { it.target }.toSet())

        val fragment = HomeUserCenterFragment()
        val g = MenuGroup(mutableListOf(MenuGroup.Item("设置", SettingsPoints.MINE_PREFERENCE_URI)))
        xposed.call(mineSections, fragment, AccountMine(mutableListOf(g)))
        assertEquals(listOf("BiliEnhancer", "设置"), g.itemList.map { it.title })

        val routerActivity = RecordingActivity()
        val response = xposed.call(blRouterRouteTo, null, RouteRequest(SettingsPoints.MINE_ENTRY_URI), routerActivity) as RouteResponse
        assertEquals(RouteResponse.Code.OK, response.code)
        assertEquals(1, routerActivity.started.size)
        assertEquals(1, moduleApp.opened)

        val avatarActivity = RecordingActivity()
        val mainFrame = BaseMainFrameFragment().also { it.activity = avatarActivity }
        val avatar = FakeView(hostContext())
        xposed.call(mainFrameViewCreated, mainFrame, avatarRoot(hostContext(), avatar), null)
        assertTrue(avatar.performLongClick())
        assertEquals(2, moduleApp.opened)
        assertEquals(1, avatarActivity.started.size)
    }

    @Test
    fun missingMainFrameFragmentLeavesAvatarPointNotFoundWithoutBlockingOtherThreePoints() {
        val defaultEntry = SettingsEntry(xposed, log, inApp, moduleApp) { connected }
        defaultEntry.points.scanAll(HidingLoader(setOf(SettingsPoints.MAIN_FRAME_FRAGMENT)))
        assertTrue(defaultEntry.points.dropLast(1).all { it.status == PointStatus.Installed(Locator.NAME) })
        assertEquals(
            PointStatus.NotFound("class ${SettingsPoints.MAIN_FRAME_FRAGMENT}"),
            defaultEntry.points.last().status,
        )
        assertEquals(setOf(mineSections, blRouterRouteTo, carrier), xposed.hooks.map { it.target }.toSet())
    }

    @Test
    fun longPressingAvatarOpensInAppSettingsWhenConnectedAndCarrierIsInstalled() {
        connected = true
        entry.points.scanAll()
        val activity = RecordingActivity()
        val fragment = BaseMainFrameFragment().also { it.activity = activity }
        val avatar = FakeView(hostContext("custom.bili.pkg"))
        xposed.call(
            mainFrameViewCreated,
            fragment,
            avatarRoot(hostContext("custom.bili.pkg"), avatar, expectedPackage = "custom.bili.pkg"),
            null,
        )

        assertTrue(avatar.performLongClick())
        assertEquals(0, moduleApp.opened)
        assertEquals(1, activity.started.size)
    }

    @Test
    fun longPressingAvatarOpensTheModuleAppsSettingsWhenTheStyleIsApp() {
        connected = true
        style = SettingsStyle.APP
        entry.points.scanAll()
        val activity = RecordingActivity()
        val fragment = BaseMainFrameFragment().also { it.activity = activity }
        val avatar = FakeView(hostContext())
        xposed.call(mainFrameViewCreated, fragment, avatarRoot(hostContext(), avatar), null)

        assertTrue(avatar.performLongClick())
        assertEquals(1, moduleApp.opened)
        assertEquals(1, activity.started.size)
    }

    @Test
    fun longPressingAvatarFallsBackToModuleAppWhenDisconnected() {
        entry.points.scanAll()
        val activity = RecordingActivity()
        val fragment = BaseMainFrameFragment().also { it.activity = activity }
        val avatar = FakeView(hostContext())
        xposed.call(mainFrameViewCreated, fragment, avatarRoot(hostContext(), avatar), null)

        assertTrue(avatar.performLongClick())
        assertEquals(1, moduleApp.opened)
        assertEquals(1, activity.started.size)
    }

    @Test
    fun longPressingAvatarFallsBackToModuleAppWhenCarrierIsMissing() {
        connected = true
        entry.points.scanAll(HidingLoader(setOf(SettingsPoints.CARRIER_FRAGMENT)))
        val activity = RecordingActivity()
        val fragment = BaseMainFrameFragment().also { it.activity = activity }
        val avatar = FakeView(hostContext())
        xposed.call(mainFrameViewCreated, fragment, avatarRoot(hostContext(), avatar), null)

        assertTrue(avatar.performLongClick())
        assertEquals(1, moduleApp.opened)
        assertEquals(1, activity.started.size)
    }

    @Test
    fun longPressingAvatarFallsBackToModuleAppWhenInAppOpenFails() {
        connected = true
        entry.points.scanAll()
        val activity = RecordingActivity(failWith = SecurityException("no"))
        val fragment = BaseMainFrameFragment().also { it.activity = activity }
        val avatar = FakeView(hostContext())
        xposed.call(mainFrameViewCreated, fragment, avatarRoot(hostContext(), avatar), null)

        assertTrue(avatar.performLongClick())
        assertEquals(1, moduleApp.opened)
        assertEquals(
            listOf(
                "settings entry: could not open com.bilibili.app.preferences.BiliPreferencesActivity",
                "settings entry: could not open io.github.bilienhancer.app.SettingsActivity",
            ),
            log.warns,
        )
    }

    @Test
    fun longPressingAvatarUsesClickedContextWhenFragmentHasNoActivity() {
        entry.points.scanAll()
        val avatarContext = FakeSettingsPage.RecordingContext()
        val avatar = FakeView(avatarContext)
        val fragment = BaseMainFrameFragment()
        xposed.call(mainFrameViewCreated, fragment, avatarRoot(avatarContext, avatar), null)

        assertTrue(avatar.performLongClick())
        assertEquals(1, moduleApp.opened)
        assertEquals(1, avatarContext.started.size)
    }

    @Test
    fun missingAvatarLayoutIdDoesNotCrashAndWarnsOnce() {
        entry.points.scanAll()
        val fragment = BaseMainFrameFragment()
        val root = avatarRoot(hostContext(), avatar = null, avatarId = 0)
        xposed.call(mainFrameViewCreated, fragment, root, null)
        xposed.call(mainFrameViewCreated, fragment, root, null)

        assertEquals(1, log.warns.size)
    }

    @Test
    fun missingAvatarViewDoesNotCrashAndWarnsOnce() {
        entry.points.scanAll()
        val fragment = BaseMainFrameFragment()
        val root = avatarRoot(hostContext(), avatar = null, avatarId = 42)
        xposed.call(mainFrameViewCreated, fragment, root, null)
        xposed.call(mainFrameViewCreated, fragment, root, null)

        assertEquals(1, log.warns.size)
    }
}
