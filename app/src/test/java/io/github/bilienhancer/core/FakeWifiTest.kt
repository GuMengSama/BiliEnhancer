package io.github.bilienhancer.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeWifiTest {
    private val log = RecordingLogger()
    private val config = Config(listOf(fakeWifi))
    private val router = Router(listOf(fakeWifi), config, log)

    private enum class NetWorkState { NotReachable, ViaWiFi, ViaWWAN, ViaETHERNET, ViaOther }
    private enum class MossNetworkType { UNKNOWN, WIFI, CELLULAR, OFFLINE, OTHER, ETHER }
    private enum class MossCellularType { NONE, C_2G, C_3G, C_4G, C_5G }
    private enum class MossTfType { NONE, U_CARD, U_PKG, C_CARD, C_PKG, T_CARD, T_PKG }
    private enum class IjkManagerNetWorkType { UNKNOWN, NONETWORK, WIFI, MOBILE, ETHERNET }
    private enum class IjkUtilsNetWorkType { NONE, WIFI, MOBILE, WIFI_METERED }
    private enum class MissingWifiTarget { ViaWWAN, MOBILE, CELLULAR, C_5G, U_CARD }

    private fun enableFakeWifi() {
        config.reload(flags(Features.FAKE_WIFI to true))
    }

    @After
    fun noErrorsLogged() {
        assertTrue("unexpected errors: ${log.errors}", log.errors.isEmpty())
    }

    @Test
    fun disabledFeatureLeavesAllHooksUntouched() {
        for (rule in fakeWifi.rules.filterIsInstance<Rule.Method>()) {
            assertSame(Outcome.Proceed, router.decide(rule.target, Call(emptyList(), Any::class.java)))
        }
    }

    @Test
    fun reachabilityMossAndIjkEnumHooksRemapOnlyCellularAndTfStates() {
        enableFakeWifi()
        val reachability = router.decide(
            FakeWifi.reachabilityCurrent,
            Call(emptyList(), NetWorkState::class.java),
        ) as Outcome.Transform
        assertSame(NetWorkState.ViaWiFi, reachability.result(NetWorkState.ViaWWAN))
        assertSame(NetWorkState.ViaWiFi, reachability.result(NetWorkState.ViaWiFi))
        assertSame(NetWorkState.NotReachable, reachability.result(NetWorkState.NotReachable))
        assertSame(NetWorkState.ViaETHERNET, reachability.result(NetWorkState.ViaETHERNET))
        assertSame(NetWorkState.ViaOther, reachability.result(NetWorkState.ViaOther))
        assertNull(reachability.result(null))

        val ijkManager = router.decide(FakeWifi.ijkManagerState, Call(emptyList(), IjkManagerNetWorkType::class.java)) as Outcome.Transform
        assertSame(IjkManagerNetWorkType.WIFI, ijkManager.result(IjkManagerNetWorkType.MOBILE))
        assertSame(IjkManagerNetWorkType.NONETWORK, ijkManager.result(IjkManagerNetWorkType.NONETWORK))
        assertSame(IjkManagerNetWorkType.ETHERNET, ijkManager.result(IjkManagerNetWorkType.ETHERNET))
        assertSame(IjkManagerNetWorkType.UNKNOWN, ijkManager.result(IjkManagerNetWorkType.UNKNOWN))

        for (target in listOf(FakeWifi.ijkUtilsState, FakeWifi.ijkUtilsType)) {
            val ijkUtils = router.decide(target, Call(emptyList(), IjkUtilsNetWorkType::class.java)) as Outcome.Transform
            assertSame(IjkUtilsNetWorkType.WIFI, ijkUtils.result(IjkUtilsNetWorkType.MOBILE))
            assertSame(IjkUtilsNetWorkType.NONE, ijkUtils.result(IjkUtilsNetWorkType.NONE))
            assertSame(IjkUtilsNetWorkType.WIFI_METERED, ijkUtils.result(IjkUtilsNetWorkType.WIFI_METERED))
        }

        val mossNet = router.decide(FakeWifi.mossNetType, Call(emptyList(), MossNetworkType::class.java)) as Outcome.Transform
        assertSame(MossNetworkType.WIFI, mossNet.result(MossNetworkType.CELLULAR))
        assertSame(MossNetworkType.OFFLINE, mossNet.result(MossNetworkType.OFFLINE))
        assertSame(MossNetworkType.ETHER, mossNet.result(MossNetworkType.ETHER))
        assertSame(MossNetworkType.UNKNOWN, mossNet.result(MossNetworkType.UNKNOWN))

        val mossCell = router.decide(FakeWifi.mossCellular, Call(emptyList(), MossCellularType::class.java)) as Outcome.Transform
        for (gen in listOf(MossCellularType.C_2G, MossCellularType.C_3G, MossCellularType.C_4G, MossCellularType.C_5G)) {
            assertSame(MossCellularType.NONE, mossCell.result(gen))
        }
        assertSame(MossCellularType.NONE, mossCell.result(MossCellularType.NONE))

        val mossTf = router.decide(FakeWifi.mossTfType, Call(emptyList(), MossTfType::class.java)) as Outcome.Transform
        for (tf in listOf(MossTfType.U_CARD, MossTfType.U_PKG, MossTfType.C_CARD, MossTfType.C_PKG, MossTfType.T_CARD, MossTfType.T_PKG)) {
            assertSame(tf.name, MossTfType.NONE, mossTf.result(tf))
        }
        assertSame(MossTfType.NONE, mossTf.result(MossTfType.NONE))
        assertNull(mossTf.result(null))
    }

    @Test
    fun wifiForMobileFallsBackWhenTargetConstantIsAbsentOrValueIsNotEnum() {
        for (value in MissingWifiTarget.entries) {
            assertSame(value.name, value, FakeWifi.wifiForMobile(value))
        }
        val nonEnum = "ViaWWAN"
        assertSame(nonEnum, FakeWifi.wifiForMobile(nonEnum))
        assertEquals(2, FakeWifi.wifiForMobile(2))
        assertNull(FakeWifi.wifiForMobile(null))
    }

    @Test
    fun runtimeHelperNetRemapsOnlyCellularCodes() {
        enableFakeWifi()
        val runtimeNet = router.decide(
            FakeWifi.runtimeHelperNet,
            Call(emptyList(), Int::class.javaPrimitiveType!!),
        ) as Outcome.Transform

        for (cellular in listOf(2, 22, 32, 42, 52)) {
            assertEquals("net=$cellular", 1, runtimeNet.result(cellular))
        }
        for (preserved in listOf(-1, 0, 1, 3, 4, 5, 12, 62, 100)) {
            assertEquals("net=$preserved", preserved, runtimeNet.result(preserved))
        }
        assertEquals("not-an-int", FakeWifi.mossWifiForMobile("not-an-int"))
        assertNull(FakeWifi.mossWifiForMobile(null))
    }

    @Test
    fun networkHeaderProtobufRewritesCellularAndClearsTfAndCellular() {
        enableFakeWifi()
        val qualityBytes = ProtoMessage.build {
            it.setVarint(2, 8192L)
            it.setVarint(3, 1700000000L)
        }
        val cellularHeader = ProtoMessage.build {
            it.setVarint(1, 2L) // CELLULAR
            it.setVarint(2, 1L) // U_CARD
            it.setString(3, "46001")
            it.setVarint(4, 4L) // C_5G
            it.addMessage(5, qualityBytes)
        }
        val wifiWithLeakedCellularAndTf = ProtoMessage.build {
            it.setVarint(1, 1L) // WIFI (e.g. already spoofed by RuntimeHelper.net())
            it.setVarint(2, 4L) // C_PKG
            it.setString(3, "46011")
            it.setVarint(4, 3L) // C_4G
            it.addMessage(5, qualityBytes)
        }
        val cleanWifiHeader = ProtoMessage.build {
            it.setVarint(1, 1L) // WIFI
            it.setString(3, "46000")
            it.addMessage(5, qualityBytes)
        }
        val offlineHeader = ProtoMessage.build {
            it.setVarint(1, 3L) // OFFLINE
            it.setVarint(2, 1L)
            it.setVarint(4, 4L)
        }
        val ethernetHeader = ProtoMessage.build {
            it.setVarint(1, 5L) // ETHERNET
        }
        val unknownHeader = ProtoMessage.build {
            it.setString(3, "46001")
        }

        for (target in listOf(FakeWifi.javaMossNetworkHeader, FakeWifi.restNetworkHeader)) {
            val transform = router.decide(target, Call(emptyList(), ByteArray::class.java)) as Outcome.Transform

            val fromCellular = ProtoMessage.parse(transform.result(cellularHeader) as ByteArray)
            assertEquals(1L, fromCellular.varint(1))
            assertNull(fromCellular.varint(2))
            assertEquals("46001", fromCellular.string(3))
            assertNull(fromCellular.varint(4))
            assertEquals(8192L, fromCellular.message(5)?.varint(2))

            val fromWifiWithLeaks = ProtoMessage.parse(transform.result(wifiWithLeakedCellularAndTf) as ByteArray)
            assertEquals(1L, fromWifiWithLeaks.varint(1))
            assertNull(fromWifiWithLeaks.varint(2))
            assertEquals("46011", fromWifiWithLeaks.string(3))
            assertNull(fromWifiWithLeaks.varint(4))
            assertEquals(1700000000L, fromWifiWithLeaks.message(5)?.varint(3))

            assertSame(cleanWifiHeader, transform.result(cleanWifiHeader))
            assertSame(offlineHeader, transform.result(offlineHeader))
            assertSame(ethernetHeader, transform.result(ethernetHeader))
            assertSame(unknownHeader, transform.result(unknownHeader))

            val empty = ByteArray(0)
            assertSame(empty, transform.result(empty))
            assertNull(transform.result(null))
        }
    }

    @Test
    fun ijkMonitorTypeRemapsOnlyCellularNetworkTypes() {
        enableFakeWifi()
        val transform = router.decide(
            FakeWifi.ijkMonitorType,
            Call(emptyList(), Int::class.javaPrimitiveType!!),
        ) as Outcome.Transform

        for (mobileType in listOf(0, 2, 3, 4, 5, 6)) {
            assertEquals("type=$mobileType", 1, transform.result(mobileType))
        }
        for (preserved in listOf(-1, 1, 7, 9, 17)) {
            assertEquals("type=$preserved", preserved, transform.result(preserved))
        }
    }

    @Test
    fun playerNetworkBadgeRemapsOnlyCellularLabels() {
        enableFakeWifi()
        val transform = router.decide(
            FakeWifi.playerNetworkBadge,
            Call(emptyList(), String::class.java),
        ) as Outcome.Transform

        for (cellular in listOf("2G", "3G", "4G", "5G")) {
            assertEquals(cellular, "wifi", transform.result(cellular))
        }
        assertEquals("wifi", transform.result("wifi"))
        assertEquals("", transform.result(""))
        assertEquals("ethernet", transform.result("ethernet"))
        assertNull(transform.result(null))
    }

    @Test
    fun missingCoreHookReportsUnhookedWhileMissingOptionalHooksStayActive() {
        enableFakeWifi()
        val required = listOf(
            FakeWifi.reachabilityCurrent,
            FakeWifi.mossNetType,
            FakeWifi.mossCellular,
            FakeWifi.mossTfType,
            FakeWifi.javaMossNetworkHeader,
            FakeWifi.runtimeHelperNet,
            FakeWifi.ijkManagerState,
            FakeWifi.ijkUtilsState,
            FakeWifi.ijkUtilsType,
        )
        assertEquals(
            HookStatus.Active(0),
            router.featureStatuses(installedPoints(*required.toTypedArray())).single().status,
        )
        val withoutMossNet = required.filterNot { it == FakeWifi.mossNetType }
        assertEquals(
            HookStatus.Unhooked(listOf(FakeWifi.mossNetType.id)),
            router.featureStatuses(installedPoints(*withoutMossNet.toTypedArray())).single().status,
        )
    }
}
