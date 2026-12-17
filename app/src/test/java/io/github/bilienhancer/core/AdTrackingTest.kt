package io.github.bilienhancer.core

import kntr.base.device.KDevice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdTrackingTest {
    private fun Feature.rule(name: String) = rules.filterIsInstance<Rule.Method>().single { it.target.name == name }

    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    private fun router(vararg keys: String): Router {
        val config = Config(Features.all).also { it.reload(flags(*keys.map { it to true }.toTypedArray())) }
        return Router(Features.all, config, RecordingLogger())
    }

    @After
    fun forgetDevice() {
        KDevice.id = null
        FakeSpec.d.f = "a1b2c3"
    }

    @Test
    fun legacyMonitorLinksAreNeitherSentNorRetriedAndEachCounts() {
        val link = "https://g.cn.miaozhen.com/x/k=1&m0=__DOWN_X__&o=__OAID__"

        assertEquals(Outcome.Return(null) to 1L, adMma.rule("k").run(Call(listOf(link, true, null), Void.TYPE)))
    }

    @Test
    fun kmpMonitorReportsCountAsDeliveredSoTheyAreDroppedRatherThanSavedForRetry() {
        val upload = adMma.rule("b").target
        val call = Call(listOf(Any(), true, null, null, null, null), Any::class.java, List(6) { Any::class.java })

        assertEquals(Outcome.Return(true), router(Features.AD_MMA).decide(upload, call))
    }

    @Test
    fun gameConversionCallbacksStopCountingOnlyRealRecords() {
        val report = adMma.rule("report")

        assertEquals(Outcome.Return(null) to 1L, report.run(Call(listOf(Any()), Void.TYPE)))
        assertEquals(Outcome.Return(null) to 0L, report.run(Call(listOf(null), Void.TYPE)))
    }

    @Test
    fun adIdentifierGettersAnswerWhatTheHostAnswersForNone() {
        val getters = listOf("getAndroidId", "getOaid", "getMacAddress", "getDnsClientIp", "getNetworkOperatorName", "carrierName", "getBootMark", "getUpdateMark")
        val answers = getters.associateWith { getter ->
            val rule = adDeviceIds.rule(getter)
            (rule.decide(Call(List(rule.target.params.size) { "context" }, String::class.java)) as Outcome.Return).value
        }

        assertEquals(
            mapOf(
                "getAndroidId" to "", "getOaid" to "", "getMacAddress" to "02:00:00:00:00:00", "getDnsClientIp" to "",
                "getNetworkOperatorName" to "", "carrierName" to "unknown", "getBootMark" to "", "getUpdateMark" to "",
            ),
            answers,
        )
    }

    class FakeSpec {
        class Holder {
            @JvmField var f: String? = "a1b2c3"
            @JvmField var g: String? = "imei"
            @JvmField var m: String? = "Pixel"
        }

        companion object {
            @JvmField val d = Holder()
        }
    }

    @Test
    fun theKmpStackForgetsTheAndroidIdItCopiedAtStartAndKeepsTheRest() {
        KDevice.id = "a1b2c3"
        val start = adDeviceIds.rule("h")

        (start.decide(Call(listOf(null), Void.TYPE, owner = FakeSpec::class.java)) as Outcome.After).action()

        assertEquals(listOf(null, "imei", "Pixel"), listOf(FakeSpec.d.f, FakeSpec.d.g, FakeSpec.d.m))
    }

    @Test
    fun withNoAndroidIdTheKmpStartLeavesTheHolderAlone() {
        forgetAndroidId(FakeSpec::class.java, javaClass.classLoader!!)

        assertEquals("a1b2c3", FakeSpec.d.f)
    }

    @Test
    fun kmpReportsWriteEveryFieldButTheIdentifiersAndTheCoordinatesWithBothOn() {
        val put = MethodRef("xo72", "put", listOf("java.lang.String", "java.lang.String"))
        val router = router(Features.AD_DEVICE_ID, Features.AD_LOCATION)
        fun field(key: String) = router.decide(put, Call(listOf(key, "v"), Void.TYPE, listOf(String::class.java, String::class.java)))

        for (key in listOf("androidid", "oaid", "mac", "dns_client_ip", "operator_type", "lng", "lat")) assertEquals(key, Outcome.Return(null), field(key))
        for (key in listOf("buvid", "imei", "network", "url")) assertEquals(key, Outcome.Proceed, field(key))
    }

    class Record {
        @JvmField var androidId = "a1b2c3"
        @JvmField var oaid = "o-1"
        @JvmField var mac = "aa:bb:cc:dd:ee:ff"
        @JvmField var dnsClientIp = "1.2.3.4"
        @JvmField var operatorType = "中国移动"
        @JvmField var lng = "116.39"
        @JvmField var buvid = "XY1"
    }

    class ContentRecord {
        @JvmField var androiDid = "a1b2c3"
    }

    @Test
    fun savedFeeRecordsLoseTheirIdentifiersAndCoordinatesWhenBothFeaturesTransformTheReadBack() {
        val record = Record()
        val content = ContentRecord()
        val read = MethodRef("com.bilibili.ad.core.report.fee_mma.FilePersistence", "b", listOf("int"))

        val outcome = router(Features.AD_DEVICE_ID, Features.AD_LOCATION).decide(read, Call(listOf(1), List::class.java)) as Outcome.Transform
        outcome.result(listOf(record, content))

        assertEquals(
            listOf("", "", "02:00:00:00:00:00", "", "", "", "XY1"),
            listOf(record.androidId, record.oaid, record.mac, record.dnsClientIp, record.operatorType, record.lng, record.buvid),
        )
        assertEquals("", content.androiDid)
    }

    @Test
    fun uiRetriesScrubOnlyTheOutgoingBatchAndKeepTheOriginalRecordKey() {
        val row = mapOf("android_id" to "id", "oaid" to "oid", "dns_client_ip" to "ip", "operator_type" to "carrier", "event" to "show")
        val key = row.hashCode()
        val call = Call(listOf(listOf(row)), String::class.java)
        assertEquals(Outcome.Proceed, router().decide(UI_REPORT_BODY, call))
        val transform = router(Features.AD_DEVICE_ID).decide(UI_REPORT_BODY, call) as Outcome.Transform
        val body = org.json.JSONObject().put("uploads", listOf(row, mapOf("operator_type" to "sim", "buvid" to "XY1"))).toString()
        val cleaned = transform.result(body) as String
        val rows = org.json.JSONObject(cleaned).getJSONArray("uploads")
        for (field in row.keys - "event") assertEquals("", rows.getJSONObject(0).getString(field))
        assertEquals("show", rows.getJSONObject(0).getString("event"))
        assertEquals("", rows.getJSONObject(1).getString("operator_type"))
        assertEquals("XY1", rows.getJSONObject(1).getString("buvid"))
        assertEquals(key, row.hashCode())
        assertEquals(cleaned, transform.result(cleaned))
        assertNull(transform.result(null))
    }

    @Test
    fun cachedMonitorLinksCannotBeSanitizedFromCurrentIdsWhenTheDeviceIdHasChanged() {
        for (name in listOf("k", "b")) {
            val legacy = name == "k"
            val send = adMma.rule(name).target
            val blocked = Outcome.Return(if (legacy) null else true)
            fun call(fresh: Boolean) = Call(
                if (legacy) listOf("https://monitor.invalid/old-id", fresh, null) else listOf(Any(), fresh, null, null, null, null),
                if (legacy) Void.TYPE else Any::class.java,
            )
            assertEquals(Outcome.Proceed, router().decide(send, call(false)))
            assertEquals(blocked, router(Features.AD_DEVICE_ID).decide(send, call(false)))
            assertEquals(Outcome.Proceed, router(Features.AD_DEVICE_ID).decide(send, call(true)))
            assertEquals(blocked, router(Features.AD_DEVICE_ID, Features.AD_MMA).decide(send, call(true)))
        }
    }

    @Test
    fun identifiersAreNotCountedAsBlocks() {
        assertNull(adDeviceIds.tally)
        assertEquals(0L, adDeviceIds.rule("getOaid").run(Call(emptyList(), String::class.java)).second)
    }
}
