package io.github.bilienhancer.hook

import android.content.Context
import com.bilibili.bililive.playercore.p2p.P2PType
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.MethodRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.danmaku.ijk.media.player.P2P

class BlockP2pTest {
    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.BLOCK_P2P) }
    private val methods = rig.methodPoints()
    private val getInstance = P2P::class.java.getMethod(
        "getInstance",
        Context::class.java,
        String::class.java,
        P2P.OnlineConfigProvider::class.java,
    )
    private val create = P2PType::class.java.getMethod("create", Int::class.javaPrimitiveType)
    private val createTo = P2PType::class.java.getMethod("createTo", Int::class.javaPrimitiveType)
    private val configProvider = P2P.OnlineConfigProvider { "{}" }

    @Before
    fun install() {
        P2P.reset()
        P2PType.reset()
        methods.scanAll()
    }

    private fun callGetInstance(trackerUrl: String = "https://tracker.test"): P2P? =
        rig.xposed.call(getInstance, null, null, trackerUrl, configProvider) as P2P?

    private fun callCreate(type: Int): P2PType =
        rig.xposed.call(create, null, type) as P2PType

    private fun callCreateTo(to: Int): P2PType =
        rig.xposed.call(createTo, null, to) as P2PType

    private fun status() = rig.router.featureStatuses(methods.statuses()).first { it.key == Features.BLOCK_P2P }.status

    @Test
    fun vodP2pGetInstanceReturnsNullWithoutInstantiatingSingletonWhenEnabled() {
        assertNull(callGetInstance())
        assertEquals(0, P2P.getInstanceCalls)
        assertNull(P2P.instance)
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun liveCreateDropsP2pAndRtcBitsWhilePreservingDolbyWhenEnabled() {
        assertEquals(P2PType.UNUSED, callCreate(P2PType.BILI_FLAG))
        assertEquals(P2PType.UNUSED, callCreate(P2PType.ALI_FLAG))
        assertEquals(P2PType.UNUSED, callCreate(P2PType.BILI_RTC_FLAG))
        assertEquals(P2PType.DOLBY, callCreate(P2PType.DOLBY_FLAG or P2PType.BILI_FLAG))
        assertEquals(listOf(0, 0, 0, P2PType.DOLBY_FLAG), P2PType.createCalls)
        assertEquals(HookStatus.Active(4), status())
    }

    @Test
    fun liveCreateLeavesUnusedAndPureDolbyUntouchedWithNoSpuriousHit() {
        assertEquals(P2PType.UNUSED, callCreate(P2PType.UNUSED_FLAG))
        assertEquals(P2PType.DOLBY, callCreate(P2PType.DOLBY_FLAG))
        assertEquals(listOf(P2PType.UNUSED_FLAG, P2PType.DOLBY_FLAG), P2PType.createCalls)
        assertEquals(HookStatus.Active(0), status())
        assertTrue(rig.routeLog.isEmpty())
    }

    @Test
    fun liveCreateToMapsP2pAndRtcCodesToUnusedWhenEnabled() {
        assertEquals(P2PType.UNUSED, callCreateTo(1))
        assertEquals(P2PType.UNUSED, callCreateTo(9))
        assertEquals(P2PType.UNUSED, callCreateTo(14))
        assertEquals(listOf(0, 0, 0), P2PType.createToCalls)
        assertEquals(HookStatus.Active(3), status())
    }

    @Test
    fun liveCreateToLeavesUnusedAndDolbyUntouchedWithNoSpuriousHit() {
        assertEquals(P2PType.UNUSED, callCreateTo(0))
        assertEquals(P2PType.DOLBY, callCreateTo(13))
        assertEquals(listOf(0, 13), P2PType.createToCalls)
        assertEquals(HookStatus.Active(0), status())
        assertTrue(rig.routeLog.isEmpty())
    }

    @Test
    fun bothVodAndLiveMethodsRunNormallyWhenDisabled() {
        rig.disable(Features.BLOCK_P2P)
        val instance = callGetInstance("https://tracker.live")
        assertNotNull(instance)
        assertEquals(1, P2P.getInstanceCalls)
        assertEquals("https://tracker.live", P2P.lastTrackerUrl)
        assertEquals(P2PType.BILI, callCreate(P2PType.BILI_FLAG))
        assertEquals(P2PType.BILI_RTC, callCreate(P2PType.BILI_RTC_FLAG))
        assertEquals(P2PType.DOLBY_FLAG or P2PType.BILI_FLAG, callCreate(P2PType.DOLBY_FLAG or P2PType.BILI_FLAG).value)
        assertEquals(P2PType.BILI, callCreateTo(1))
        assertEquals(P2PType.BILI_RTC, callCreateTo(14))
        assertEquals(HookStatus.Off, status())
    }

    @Test
    fun missingHostClassReportsUnhookedNamingTheMissingPoints() {
        val vodBare = AdapterRig(registry = Features.all).also { it.enable(Features.BLOCK_P2P) }
        val vodPoints = vodBare.methodPoints()
        vodPoints.scanAll(HidingLoader(setOf("tv.danmaku.ijk.media.player.P2P")))
        val p2pRef = MethodRef(
            "tv.danmaku.ijk.media.player.P2P",
            "getInstance",
            listOf("android.content.Context", "java.lang.String", "tv.danmaku.ijk.media.player.P2P\$OnlineConfigProvider"),
        )
        assertEquals(
            HookStatus.Unhooked(listOf(p2pRef.id)),
            vodBare.router.featureStatuses(vodPoints.statuses()).first { it.key == Features.BLOCK_P2P }.status,
        )

        val liveBare = AdapterRig(registry = Features.all).also { it.enable(Features.BLOCK_P2P) }
        val livePoints = liveBare.methodPoints()
        livePoints.scanAll(HidingLoader(setOf("com.bilibili.bililive.playercore.p2p.P2PType")))
        val createRef = MethodRef("com.bilibili.bililive.playercore.p2p.P2PType", "create", listOf("int"))
        val createToRef = MethodRef("com.bilibili.bililive.playercore.p2p.P2PType", "createTo", listOf("int"))
        assertEquals(
            HookStatus.Unhooked(listOf(createRef.id, createToRef.id)),
            liveBare.router.featureStatuses(livePoints.statuses()).first { it.key == Features.BLOCK_P2P }.status,
        )
    }

    @Test
    fun countsHitsAcrossAllRulesAndLogsOnlyFirstHitRoute() {
        callCreate(P2PType.UNUSED_FLAG)
        callCreateTo(13)
        assertEquals(HookStatus.Active(0), status())
        assertTrue(rig.routeLog.isEmpty())

        callGetInstance()
        callCreate(P2PType.BILI_FLAG)
        callCreateTo(14)

        assertEquals(HookStatus.Active(3), status())
        assertEquals(listOf("hit feature=${Features.BLOCK_P2P} route=tv.danmaku.ijk.media.player.P2P.getInstance"), rig.routeLog)
    }
}
