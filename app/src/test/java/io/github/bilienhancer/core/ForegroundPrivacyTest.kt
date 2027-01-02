package io.github.bilienhancer.core

import java.util.Collections
import java.util.TreeMap
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ForegroundPrivacyTest {
    private val rules = foregroundPrivacy.rules.filterIsInstance<Rule.Method>()

    private fun rule(name: String) = rules.single { it.target.name == name }

    private fun rule(target: MethodRef) = rules.single { it.target == target }

    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    private fun report(event: String, extras: Map<String, String>?) = listOf(true, 4, event, extras, "001538", 1, false)

    private fun foregroundMap() = hashMapOf(
        "openudid" to "android-id", "idfa" to "imei", "mac" to "02:11:22:33:44:55", "oaid" to "oaid",
        "session_id" to "session", "drmid" to "drm", "local_buvid" to "XY123", "is_open_vpn" to "1",
    )

    private val scrubbed = mapOf("session_id" to "session")

    @Test
    fun foregroundReportLosesDeviceIdsAndVpnWithoutEditingTheHostMap() {
        for (event in listOf("app.active.startup-infra.sys", "app.active.startup-copy.sys")) {
            val host = foregroundMap()

            assertEquals("every overload ends in this one", 7, rule("report").target.params.size)
            val (outcome, blocked) = rule("report").run(Call(report(event, host), Void.TYPE))

            assertEquals(Outcome.Rewrite(report(event, scrubbed)), outcome)
            assertEquals(1L, blocked)
            assertEquals("android-id", host["openudid"])
        }
    }

    /** What each event of 9.25.0 was seen to hold in the queue, or puts together in the dex. */
    private val eventIds = mapOf(
        "player.player.start.all.player" to setOf("android_id"),
        "united.player-video-detail.0.0.pv" to setOf("android_id", "pub_oaid"),
        "main.ugc-video-detail-vertical.0.0.show" to setOf("android_id"),
        "app.active.startup.sys" to setOf("openudid", "idfa", "mac", "oaid", "drmid", "buvid3", "local_buvid"),
        "app.active.duration.sys" to setOf("openudid", "idfa", "mac", "oaid", "drmid", "buvid3", "local_buvid", "buvid_fp"),
        "app.active.duration-infra.sys" to setOf("openudid", "idfa", "mac", "oaid", "drmid", "buvid3", "local_buvid", "buvid_fp", "deviceid_fp"),
        "app.active.growth.sys" to setOf("imei", "oaid"),
        "app.active.growth_test3.sys" to setOf("imei", "oaid", "androidid"),
        "infra.ids" to setOf("guest_id", "oaid", "imei", "mac", "androidId", "drmId", "wp_drmId", "oaid_direct"),
        "app.active.devicefingerprint.sys" to setOf("android_id", "serial", "guid"),
    )

    private val shared = mapOf("session_id" to "session", "duration" to "12", "avid" to "")

    @Test
    fun everyReportIsStillSentWithoutItsDeviceIds() {
        for ((event, ids) in eventIds) {
            val host = HashMap(shared + ids.associateWith { "id" })
            val before = HashMap(host)

            assertEquals(event, Outcome.Rewrite(report(event, shared)) to 1L, rule("report").run(Call(report(event, host), Void.TYPE)))
            assertEquals(event, before, host)
        }
    }

    /** Clicks, page views and the player do not pass `Neurons.report`; the event they become is built from (category, page, logId, event, fields). */
    @Test
    fun newEventsOfTheKmpEngineLoseTheirDeviceIds() {
        fun row(event: String, fields: Map<String, String>) = listOf(9, 1, "001538", event, fields)
        for ((event, ids) in eventIds) {
            val host = HashMap(shared + ids.associateWith { "id" })

            assertEquals(event, Outcome.Rewrite(row(event, shared)) to 1L, rule(KMP_EVENT_CTOR).run(Call(row(event, host), Void.TYPE)))
            assertEquals(event, shared.keys + ids, host.keys)
        }
    }

    @Test
    fun newEventsOfTheOldEngineLoseTheirDeviceIds() {
        val fields = rule(NEURON_EVENT_FIELDS)
        assertEquals(Outcome.Rewrite(listOf(shared)) to 0L, fields.run(Call(listOf(shared + ("android_id" to "id")), Map::class.java)))
        assertEquals(Outcome.Proceed to 0L, fields.run(Call(listOf(shared), Map::class.java)))
    }

    @Test
    fun theKmpPublicFieldsAreNeededOnlyFromTheVersionThatHasThem() {
        val config = Config(listOf(foregroundPrivacy)).also { it.reload(flags(Features.FOREGROUND_PRIVACY to true)) }
        fun status(host: Long, missing: MethodRef?): HookStatus {
            val router = Router(listOf(foregroundPrivacy), config, RecordingLogger(), host)
            val points = rules.map { it.target.id }.filter { it != missing?.id }.associateWith { PointStatus.Installed(Locator.NAME) }
            return router.featureStatuses(points).single { it.key == Features.FOREGROUND_PRIVACY }.status
        }

        assertEquals(HookStatus.Active(0), status(9_210_300, missing = KMP_PUBLIC_FIELDS))
        for (host in listOf(9_220_300L, 9_260_300L)) {
            assertEquals(HookStatus.Active(0), status(host, missing = null))
            assertEquals(HookStatus.Unhooked(listOf(KMP_PUBLIC_FIELDS.id)), status(host, missing = KMP_PUBLIC_FIELDS))
        }
    }

    @Test
    fun theOaidIsNotAddedToEveryEvent() {
        for (target in listOf(KMP_PUBLIC_FIELDS, NEURON_PUBLIC_FIELDS)) {
            val (outcome, blocked) = rule(target).run(Call(emptyList(), Map::class.java))
            val read = (outcome as Outcome.Transform).result
            val host = mutableMapOf("pub_oaid" to "id", "pub_other" to "1")

            assertEquals(mapOf("pub_other" to "1"), read(host))
            assertEquals("id", host["pub_oaid"])
            assertEquals(0L, blocked)
            val without = mapOf("pub_other" to "1")
            assertSame(without, read(without))
            assertNull(read(null))
        }
    }

    /** Each of these is a session, a course, a TV or an ad in 9.25.0, or a flag another event has for itself. */
    @Test
    fun playAndHeartbeatReportsGoWithoutTheOaid() {
        val shared = Collections.unmodifiableMap(mapOf("access_key" to "k", "oaid" to "0a1b", "platform" to "android"))
        val clean = (rule(PLAY_REPORT).run(Call(emptyList(), Map::class.java)).first as Outcome.Transform).result
        assertEquals(mapOf("access_key" to "k", "oaid" to "", "platform" to "android"), clean(shared))
        assertNull(clean(null))

        val heartbeat = object : HashMap<String, String>(mapOf("aid" to "170001", "oaid" to "0a1b")) {
            override fun put(key: String, value: String): String = throw UnsupportedOperationException("Immutable")
        }
        (rule(HEARTBEAT_CTOR).run(Call(emptyList(), Void.TYPE, receiver = heartbeat)).first as Outcome.After).action()
        assertEquals(mapOf("aid" to "170001", "oaid" to ""), heartbeat)
    }

    @Test
    fun addressesInAnEventLoseTheLoginKey() {
        val fields = mapOf(
            "request" to "https://api.bilibili.com/x/report/click/now?access_key=0a1b2c&appkey=1d8b",
            "referer" to "bilibili://browser?url=https%3A%2F%2Fa.com%3Faccess_key%3D0a1b2c%26from%3D1",
            "twice" to "bilibili://browser?url=https%253A%252F%252Fa.com%253Faccess_key%253D0a1b2c%2526from%253D1",
            "json" to """{\"url\":\"https://a.com/x?access_key=0a1b2c\"}""",
            "fragment" to "https://a.com/x?access_key=0a1b2c#top",
            "code" to "404",
        )
        assertEquals(
            mapOf(
                "request" to "https://api.bilibili.com/x/report/click/now?access_key=&appkey=1d8b",
                "referer" to "bilibili://browser?url=https%3A%2F%2Fa.com%3Faccess_key%3D%26from%3D1",
                "twice" to "bilibili://browser?url=https%253A%252F%252Fa.com%253Faccess_key%253D%2526from%253D1",
                "json" to """{\"url\":\"https://a.com/x?access_key=\"}""",
                "fragment" to "https://a.com/x?access_key=#top",
                "code" to "404",
            ),
            withoutStatisticsIds("track.ops.cdnerror.track", fields),
        )
        assertNull(withoutStatisticsIds("track.ops.cdnerror.track", mapOf("code" to "404", "url" to "https://a.com/?access_key=&b=1")))
    }

    @Test
    fun aMapTheHostStillFillsOrWithOtherKeysDoesNotEndTheFeature() {
        var reads = 0
        val filling = object : HashMap<String, String>(mapOf("oaid" to "o", "page" to "1")) {
            override val entries: MutableSet<MutableMap.MutableEntry<String, String>>
                get() = if (++reads == 1) throw ConcurrentModificationException() else super.entries
        }
        assertEquals(mapOf("page" to "1"), withoutStatisticsIds("e", filling))
        assertNull(withoutStatisticsIds("e", TreeMap(mapOf(1 to "a"))))
    }

    @Test
    fun aMapThatNeverHoldsStillIsLeftOutWhole() {
        val restless = object : HashMap<String, String>(mapOf("oaid" to "o", "page" to "1")) {
            override val entries: MutableSet<MutableMap.MutableEntry<String, String>>
                get() = throw ConcurrentModificationException()
        }
        assertEquals(emptyMap<Any, Any>(), withoutStatisticsIds("e", restless))
    }

    @Test
    fun keysThatMeanSomethingElseStay() {
        val others = mapOf(
            "live.room.player.first-frame" to mapOf("guid" to "play", "serial" to "1"),
            "track.live.old-heartbeat.sys" to mapOf("guid" to "live"),
            "pugv.detail.0.0.pv" to mapOf("ssid" to "course"),
            "player.player.devices.0.click" to mapOf("device_id" to "tv", "deviceId" to "tv"),
            "ad.show" to mapOf("adid" to "ad", "did" to "1", "sn" to "2"),
            "live.guest" to mapOf("guest_id" to "guest"),
            "app.active.other.sys" to mapOf("is_open_vpn" to "1"),
        )
        for ((event, fields) in others) {
            assertEquals(event, Outcome.Proceed to 0L, rule("report").run(Call(report(event, fields), Void.TYPE)))
            assertEquals(event, Outcome.Proceed to 0L, rule(KMP_EVENT_CTOR).run(Call(listOf(9, 1, "log", event, fields), Void.TYPE)))
        }
        assertEquals(Outcome.Proceed to 0L, rule("report").run(Call(report("app.active.startup-infra.sys", null), Void.TYPE)))
    }

    @Test
    fun infoEyesTaskLosesAndroidIdImeiAndOaid() {
        assertEquals(Array<String>::class.java.name, rule("report2").target.params.last())
        val fields = arrayOf("app.active.startup-copy.sys", "show", "android-id", "imei", "session", "oaid")

        val outcome = rule("report2").run(Call(listOf(true, "000225", fields), Void.TYPE)).first

        val args = (outcome as Outcome.Rewrite).args
        assertArrayEquals(arrayOf("app.active.startup-copy.sys", "show", "", "", "session", ""), args[2] as Array<*>)
        assertEquals("android-id", fields[2])
        assertEquals(Outcome.Proceed, rule("report2").run(Call(listOf(true, "000226", fields), Void.TYPE)).first)
        assertEquals(Outcome.Proceed, rule("report2").run(Call(listOf(true, "000225", args[2]), Void.TYPE)).first)
        // Clicks and shares have the same task and as many fields.
        val share = arrayOf("app_source", "show", "WEIXIN", "ugc", "buvid", "1700000000")
        assertEquals(Outcome.Proceed, rule("report2").run(Call(listOf(true, "000225", share), Void.TYPE)).first)
        assertNull(withoutQueryIds("000225", PUBLIC + share.joinToString("|")))
    }

    @Test
    fun startupDurationAndFingerprintTasksLoseTheirIds() {
        val tasks = mapOf(
            "000586" to (listOf("1", "60", "aid", "imei", "mac", "", "", "", "oaid", "", "drm", "buvid") to listOf("1", "60", "", "", "", "", "", "", "", "", "", "")),
            "000093" to (listOf("s", "1", "2", "3", "aid", "imei", "mac", "0", "", "", "", "", "oaid", "drm") to listOf("s", "1", "2", "3", "", "", "", "0", "", "", "", "", "", "")),
            "000773" to (listOf("aid", "serial", "guid") to listOf("", "", "")),
        )
        for ((task, fields) in tasks) {
            val (host, clean) = fields
            val outcome = rule("report2").run(Call(listOf(true, task, host.toTypedArray()), Void.TYPE)).first
            assertEquals(task, clean, ((outcome as Outcome.Rewrite).args[2] as Array<*>).toList())
            assertEquals(Outcome.Proceed, rule("report2").run(Call(listOf(true, task, clean.toTypedArray()), Void.TYPE)).first)
            assertEquals(task, PUBLIC + clean.joinToString("|"), withoutQueryIds(task, PUBLIC + host.joinToString("|")))
            assertNull(task, withoutQueryIds(task, PUBLIC + clean.joinToString("|")))
            // Another version's task has other fields in other places.
            assertEquals(Outcome.Proceed, rule("report2").run(Call(listOf(true, task, (host + "x").toTypedArray()), Void.TYPE)).first)
        }
    }

    @Test
    fun storedQueryStringLosesIdsAndKeepsEverythingElse() {
        assertEquals(
            "${PUBLIC}app.active.startup-copy.sys|show|||session|",
            withoutQueryIds("000225", "${PUBLIC}app.active.startup-copy.sys|show|android-id|imei|session|oaid"),
        )
        assertNull(withoutQueryIds("000225", "${PUBLIC}app.active.startup-copy.sys|show|||session|"))
        assertNull(withoutQueryIds("000226", "${PUBLIC}main.other.event|show|a|b|c|d"))
        assertNull(withoutQueryIds("000225", "20261216120000"))
    }

    /** Stands in for `InfoEyesEventV2`: the task and query string sit in renamed String fields of its superclass. */
    open class StoredEvent(@JvmField var e: String?, @JvmField var f: String?)

    class StoredEventV2(task: String?, query: String?) : StoredEvent(task, query) {
        @JvmField var d: String? = "20261216120000"
    }

    @Test
    fun serializingAStoredEventBlanksItsIdsInPlace() {
        val event = StoredEventV2("000225", "pub|app.active.startup-copy.sys|show|a|b|session|c")
        val other = StoredEventV2("000226", "pub|app.active.startup-copy.sys|show|a|b|session|c")
        val serialize = rule(MethodRef("com.bilibili.lib.infoeyes.v2.InfoEyesEventV2", "c"))

        assertEquals(Outcome.Watched, serialize.decide(Call(emptyList(), String::class.java, receiver = event)))
        serialize.decide(Call(emptyList(), String::class.java, receiver = other))

        assertEquals("pub|app.active.startup-copy.sys|show|||session|", event.f)
        assertEquals("000225", event.e)
        assertEquals("pub|app.active.startup-copy.sys|show|a|b|session|c", other.f)
    }

    @Test
    fun rowsSavedBeforeTheSwitchWasOnUploadWithoutTheirIds() {
        val saved = StoredEventV2("000225", "42|9.25.0|1|46000|app.active.startup-copy.sys|show|a|b|session|c")
        val other = StoredEventV2("000226", "42|9.25.0|1|46000|main.other.event|show|a|b|session|c")
        val upload = rule(INFO_EYES_UPLOAD)

        assertEquals(Outcome.Watched to 0L, upload.run(Call(listOf(listOf(saved, null, other)), Void.TYPE)))

        assertEquals("42|9.25.0|1|46000|app.active.startup-copy.sys|show|||session|", saved.f)
        assertEquals("42|9.25.0|1|46000|main.other.event|show|a|b|session|c", other.f)
    }

    @Test
    fun queuedForegroundEventsLoseIdsWhenReplayed() {
        val ctor = rule(NEURON_EVENT_CTOR)
        val stored = foregroundMap()

        val outcome = ctor.decide(Call(listOf("log", "app.active.startup-infra.sys", 0, 4, null, stored, null), Void.TYPE))

        assertEquals(Outcome.Rewrite(listOf("log", "app.active.startup-infra.sys", 0, 4, null, scrubbed, null)), outcome)
        assertEquals("oaid", stored["oaid"])
    }

    @Test
    fun storedKmpEventsLoseIdsWhenReplayed() {
        fun row(fields: Any?, extra: Any?) = listOf(1, "log", "app.active.startup.sys", fields, 2L, 4, null, 1, extra)
        val dirty = shared + ("openudid" to "id")

        assertEquals(Outcome.Rewrite(row(shared, shared)) to 0L, rule(KMP_STORED_EVENT_CTOR).run(Call(row(dirty, dirty), Void.TYPE)))
        assertEquals(Outcome.Rewrite(row(shared, shared)) to 0L, rule(KMP_STORED_EVENT_CTOR).run(Call(row(shared, dirty), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, rule(KMP_STORED_EVENT_CTOR).run(Call(row(shared, null), Void.TYPE)))
    }

    @Test
    fun onlyTheLogLinesWithTheIdsAreDropped() {
        val log = rule("i")
        assertEquals(Outcome.Return(null), log.decide(Call(listOf("reportForeground", "{openudid=a}"), Void.TYPE)))
        assertEquals(Outcome.Return(null), log.decide(Call(listOf("report start up", "{openudid=a}"), Void.TYPE)))
        assertEquals(Outcome.Return(null), log.decide(Call(listOf("APP-TRACER", "report duration is{openudid=a}"), Void.TYPE)))
        assertEquals(Outcome.Proceed, log.decide(Call(listOf("APP-TRACER", "start session first"), Void.TYPE)))
        assertEquals(Outcome.Proceed, log.decide(Call(listOf("other", "{openudid=a}"), Void.TYPE)))
    }

    private companion object {
        /** The fields every V2 event starts with: account, version, network, operator. */
        const val PUBLIC = "42|9.25.0|1|46000|"
    }
}
