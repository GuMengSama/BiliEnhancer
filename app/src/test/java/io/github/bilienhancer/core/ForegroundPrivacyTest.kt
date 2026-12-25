package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForegroundPrivacyTest {
    private fun rule(name: String) = foregroundPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target.name == name }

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

    @Test
    fun otherReportsAndScrubbedOnesPassUntouched() {
        val report = rule("report")
        assertEquals(Outcome.Proceed to 0L, report.run(Call(report("app.active.access-status.sys", foregroundMap()), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, report.run(Call(report("app.active.startup-infra.sys", scrubbed), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, report.run(Call(report("app.active.startup-infra.sys", null), Void.TYPE)))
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
    }

    @Test
    fun storedQueryStringLosesIdsAndKeepsEverythingElse() {
        assertEquals(
            "pub|1|ch|app.active.startup-copy.sys|show|||session|",
            withoutForegroundQueryIds("pub|1|ch|app.active.startup-copy.sys|show|android-id|imei|session|oaid"),
        )
        assertEquals(
            "pub|app.active.startup-copy.sys|show|||session||tail",
            withoutForegroundQueryIds("pub|app.active.startup-copy.sys|show|a|b|session|c|tail"),
        )
        assertNull(withoutForegroundQueryIds("pub|app.active.startup-copy.sys|show|||session|"))
        assertNull(withoutForegroundQueryIds("pub|main.other.event|show|a|b|c|d"))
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
        val serialize = rule("c")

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
        val upload = foregroundPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target == INFO_EYES_UPLOAD }

        assertEquals(Outcome.Watched to 0L, upload.run(Call(listOf(listOf(saved, null, other)), Void.TYPE)))

        assertEquals("42|9.25.0|1|46000|app.active.startup-copy.sys|show|||session|", saved.f)
        assertEquals("42|9.25.0|1|46000|main.other.event|show|a|b|session|c", other.f)
    }

    @Test
    fun queuedForegroundEventsLoseIdsWhenReplayed() {
        val ctor = foregroundPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target == NEURON_EVENT_CTOR }
        val stored = foregroundMap()

        val outcome = ctor.decide(Call(listOf("log", "app.active.startup-infra.sys", 0, 4, null, stored, null), Void.TYPE))

        assertEquals(Outcome.Rewrite(listOf("log", "app.active.startup-infra.sys", 0, 4, null, scrubbed, null)), outcome)
        assertEquals("oaid", stored["oaid"])
    }

    @Test
    fun onlyTheForegroundLogLineIsDropped() {
        val log = rule("i")
        assertEquals(Outcome.Return(null), log.decide(Call(listOf("reportForeground", "{openudid=a}"), Void.TYPE)))
        assertEquals(Outcome.Proceed, log.decide(Call(listOf("other", "{openudid=a}"), Void.TYPE)))
    }
}
