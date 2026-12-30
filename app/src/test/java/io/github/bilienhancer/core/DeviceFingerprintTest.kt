package io.github.bilienhancer.core

import kotlinx.atomicfu.AtomicRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceFingerprintTest {
    private fun rule(target: MethodRef) = deviceFingerprint.rules.filterIsInstance<Rule.Method>().single { it.target == target }

    private fun Rule.Method.run(vararg args: Any?, receiver: Any? = null): Pair<Outcome, Long> =
        Blocked.tally { decide(Call(args.toList(), Any::class.java, receiver = receiver)) }

    private val stopped = Outcome.Return(null) to 1L
    private val untouched = Outcome.Proceed to 0L

    @Test
    fun theFingerprintIsNeverUploadedAndTheUploadDoesNotRunAgain() {
        assertEquals(stopped, rule(FINGERPRINT_UPLOAD).run())
    }

    @Test
    fun theServerDoesNotLearnWhichOfItsAppsAreInstalled() {
        val bits = rule(INSTALLED_APP_BITS)
        assertEquals(Outcome.Rewrite(listOf("context", """["-", "-"]""")) to 0L, bits.run("context", """["com.example.app", "com.tencent.mm"]"""))
        assertEquals(Outcome.Rewrite(listOf("context", null)) to 0L, bits.run("context", null))
    }

    @Test
    fun theRequestThatOnlyCarriesTheDeviceInfoIsStopped() {
        assertEquals(stopped, rule(DEVICE_INFO_REPORT).run())
    }

    @Test
    fun feedRequestsGoOutWithoutTheDeviceInfoHeader() {
        val builder = Any()
        val header = rule(ADD_HEADER)

        assertEquals(Outcome.Return(builder) to 0L, header.run("DeviceInfo", "packed", receiver = builder))
        for (name in listOf("AppList", "Buvid", "x-exbadbasket")) assertEquals(untouched, header.run(name, "1", receiver = builder))
    }

    @Test
    fun onlyTheRiskReportNobodyAskedForIsStopped() {
        val collect = rule(RISK_COLLECT)

        assertEquals(stopped, collect.run("spontaneous", true, null, null, null))
        assertEquals(untouched, collect.run("/x/some/api", false, "m", "f", null))
    }

    @Test
    fun theFingerprintLosesAppNamesAndDeviceIdsAndKeepsTheRest() {
        val main = mapOf(
            "apps" to """["1,com.android.settings"]""", "androidapp20" to """["1,com.tencent.mm"]""", "androidsysapp20" to """["1,com.android.stk"]""",
            "accessibility_service" to """["com.example.reader/.Service"]""", "androidappcnt" to "144", "sys_app_cnt" to "139",
            "adid" to "4f5d912a5d49cb47", "oaid" to "o", "vaid" to "v", "aaid" to "a", "guid" to "g", "drmid" to "d", "mac" to "02:00", "imei" to null,
            "net" to """["wlan0,192.168.1.5,02:00"]""", "network" to "WIFI",
            "simulator_attr" to """{"ro.hardware":"qcom", "ro.serialno":"R58N", "ro.kernel.qemu":""}""",
            "model" to "Pixel 8", "root" to "0", "sensor" to """["Gyroscope"]""", "mid" to "1",
        )
        val properties = mapOf("ro.serialno" to "R58N", "ro.boot.serialno" to "R58N", "net.hostname" to "h", "net.gprs.local-ip" to "10.0.0.2", "ro.build.type" to "user")
        val system = mapOf("serial" to "R58N", "device" to "shiba")

        val (outcome) = rule(FINGERPRINT_DATA).run(main, properties, system)

        assertEquals(
            Outcome.Rewrite(
                listOf(
                    mapOf(
                        "apps" to "[]", "androidapp20" to "[]", "androidsysapp20" to "[]", "accessibility_service" to "[]",
                        "androidappcnt" to "0", "sys_app_cnt" to "0",
                        "adid" to "", "oaid" to "", "vaid" to "", "aaid" to "", "guid" to "", "drmid" to "", "mac" to "", "imei" to "",
                        "net" to "[]", "network" to "WIFI",
                        "simulator_attr" to """{"ro.hardware":"qcom", "ro.serialno":"", "ro.kernel.qemu":""}""",
                        "model" to "Pixel 8", "root" to "0", "sensor" to """["Gyroscope"]""", "mid" to "1",
                    ),
                    mapOf("ro.serialno" to "", "ro.boot.serialno" to "", "net.hostname" to "", "net.gprs.local-ip" to "", "ro.build.type" to "user"),
                    mapOf("serial" to "", "device" to "shiba"),
                ),
            ),
            outcome,
        )
        assertEquals("the host's own map stays", "144", main["androidappcnt"])
    }

    @Test
    fun bothSignInsSendTheirDeviceInfoWithoutIdsInTheTypesTheHostUses() {
        val info = mapOf("androidappcnt" to 144, "androidapp20" to "[x]", "wifimaclist" to listOf("02:00"), "imei" to "8612", "udid" to null, "ssid" to "home", "rc_app_code" to "10110", "os" to "android")
        val expected = mapOf("androidappcnt" to 0, "androidapp20" to "[]", "wifimaclist" to emptyList<Any>(), "imei" to "", "udid" to "", "ssid" to "", "rc_app_code" to "00000", "os" to "android")

        for (target in listOf(DEVICE_META, KMP_DEVICE_META)) {
            val (outcome) = rule(target).run()
            assertEquals(expected, (outcome as Outcome.Transform).result(info))
            assertEquals(null, outcome.result(null))
        }
    }

    @Test
    fun theShumengSdkIsSwitchedOffTheWayBilibiliDoesIt() {
        class Switch { @JvmField val enabled = java.lang.Boolean.parseBoolean("true") }
        val switch = Switch()
        assertTrue(switch.enabled)

        val (outcome) = rule(SHUMENG_SWITCH).run(null, receiver = switch)
        (outcome as Outcome.After).action()

        assertFalse(Switch::class.java.getField("enabled").getBoolean(switch))
    }

    private enum class State { UNRESOLVED, ENABLED, DISABLED }

    @Test
    fun theShumengSwitchThatWaitsForTheSetupIsOffBeforeIt() {
        class Switch(@JvmField val decision: Any?) { @JvmField val state = AtomicRef(State.UNRESOLVED) }
        val switch = Switch("dd")

        val (outcome) = rule(SHUMENG_SWITCH).run("dd", receiver = switch)
        (outcome as Outcome.After).action()

        assertEquals(State.DISABLED, switch.state.value)
        assertEquals("dd", switch.decision)
    }

    @Test
    fun statisticsThatOnlyCarryDeviceIdsStopAndOthersGoOut() {
        fun report(event: String) = rule(NEURONS_REPORT_FULL).run(true, 4, event, mapOf("oaid" to "o"), "001538", 1, false)
        for (event in listOf("app.active.devicefingerprint.sys", "app.active.collect_general_device_id.sys", "app.active.collect_general_device_id_test.sys")) {
            assertEquals(event, stopped, report(event))
        }
        assertEquals(untouched, report("app.active.startup.sys"))

        fun track(event: String) = rule(NEURONS_TRACK).run(false, event, mapOf("from_appinfo_app" to "[com.tencent.mm]"), 1, null)
        assertEquals(stopped, track("privacy.applist"))
        assertEquals(untouched, track("infra.setup"))

        assertEquals(Outcome.Return(null), rule(INFO_EYES_REPORT).run(true, "000773", arrayOf("id")).first)
        assertEquals(Outcome.Proceed, rule(INFO_EYES_REPORT).run(true, "000225", arrayOf("id")).first)
    }

    @Test
    fun rowsQueuedBeforeTheSwitchWasOnLoseTheirIdsInBothQueues() {
        val ids = mapOf("android_id" to "4f5d", "serial" to "R58N", "guid" to "g", "network" to "wifi")
        val left = mapOf("network" to "wifi")
        val row = listOf("log", "app.active.devicefingerprint.sys", 0, 4, null, ids, null)
        val pushRow = listOf(4, "id", "app.active.collect_general_device_id.sys", null, 0L, 0, null, mapOf("imei" to "8612", "androidId" to "4f5d", "oaid" to "o"), 1)

        assertEquals(Outcome.Rewrite(row.toMutableList().apply { this[5] = left }), rule(NEURON_EVENT_CTOR).run(*row.toTypedArray()).first)
        assertEquals(Outcome.Rewrite(pushRow.toMutableList().apply { this[7] = emptyMap<String, String>() }), rule(STORED_EVENT_CTOR).run(*pushRow.toTypedArray()).first)
        val other = row.toMutableList().apply { this[1] = "app.active.startup.sys" }
        assertEquals(Outcome.Proceed, rule(NEURON_EVENT_CTOR).run(*other.toTypedArray()).first)
    }
}
