package io.github.bilienhancer.core

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class CrashNavigationPrivacyTest {
    /** Stands in for Bugly's crash record: user data in `S`, the crash callback's extras in `O`. */
    class BuglyRecord(@JvmField var S: Map<String, String>?, @JvmField var O: Map<String, String>?, @JvmField var q: String = "at a.b(c.java:1)")

    private val rules = crashNavigationPrivacy.rules.filterIsInstance<Rule.Method>()

    private fun rule(className: String, name: String) = rules.single { it.target.className.endsWith(className) && it.target.name == name }

    private fun Rule.Method.run(call: Call): Pair<Outcome, Long> = Blocked.tally { decide(call) }

    private val history = "2026/12/16 10:00:00:000 tv.danmaku.bili.MainActivityV2 resume\n"
    private val bizExt = """{"infra":{"deeplink":"bilibili://search?keyword=secret","crash_tribe_bundles":"x:1"}}"""

    @Test
    fun webViewAddressesNeverReachEitherReporterAndCountOncePerPage() {
        val reporter = rule("CrashReporter", "addExtra").run(Call(listOf("webview_url", "https://m.bilibili.com/a"), Void.TYPE))
        val blCrash = rule("BLCrash", "addExtra").run(Call(listOf("webview_url", "https://m.bilibili.com/a"), Void.TYPE))

        assertEquals(Outcome.Return(null) to 1L, reporter)
        assertEquals(Outcome.Return(null) to 0L, blCrash)
    }

    @Test
    fun otherExtrasPassUnchanged() {
        assertEquals(Outcome.Proceed to 0L, rule("CrashReporter", "addExtra").run(Call(listOf("player", "ijk"), Void.TYPE)))
        assertEquals(Outcome.Proceed to 0L, rule("BLCrash", "addExtra").run(Call(listOf("player", "ijk"), Void.TYPE)))
    }

    @Test
    fun bothReportersReadAnEmptyPageHistory() {
        assertEquals(Outcome.Return("") to 0L, rule("IPCAppStateManager", "getActivityHistory").run(Call(listOf("context"), String::class.java)))
    }

    @Test
    fun savedBuglyCrashesUploadWithoutTheAddressOrRouteAndKeepTheRest() {
        val record = BuglyRecord(
            S = mapOf("extra_webview_url" to "https://m.bilibili.com/a", "extra_player" to "ijk"),
            O = mapOf("deeplink" to "bilibili://video/BV1", "pkgIds" to "7f"),
        )

        val outcome = rule("crash.b", "a").run(Call(listOf("context", record, "info"), Any::class.java))

        assertEquals(Outcome.Watched to 0L, outcome)
        assertEquals(mapOf("extra_webview_url" to "", "extra_player" to "ijk"), record.S)
        assertEquals(mapOf("deeplink" to "", "pkgIds" to "7f"), record.O)
        assertEquals("at a.b(c.java:1)", record.q)
    }

    /** Stands in for Bugly's session record, with its user data in `r`. */
    class BuglySession(@JvmField var r: Map<String, String>?)

    @Test
    fun savedBuglySessionsUploadWithoutTheAddressAndKeepTheRest() {
        val data = mapOf("extra_webview_url" to "https://m.bilibili.com/a", "extra_player" to "ijk")
        val session = BuglySession(data)

        val outcome = rule("proguard.a", "a").run(Call(listOf(session), Any::class.java))

        assertEquals(Outcome.Watched to 0L, outcome)
        assertEquals(mapOf("extra_webview_url" to "", "extra_player" to "ijk"), session.r)
        assertEquals("https://m.bilibili.com/a", data["extra_webview_url"])
        assertEquals(Outcome.Watched, rule("proguard.a", "a").decide(Call(listOf(null), Any::class.java)))
    }

    @Test
    fun aBuglyRecordWithoutTheMapsStillUploads() {
        val build = rule("crash.b", "a")
        assertEquals(Outcome.Watched, build.decide(Call(listOf("context", Any(), "info"), Any::class.java)))
        assertEquals(Outcome.Watched, build.decide(Call(listOf("context", null, "info"), Any::class.java)))
        val empty = BuglyRecord(S = null, O = null)
        build.decide(Call(listOf("context", empty, "info"), Any::class.java))
        assertEquals(null, empty.S)
    }

    @Test
    fun crashEventsLoseTheirNavigationWhenSentWithoutEditingTheStoredMaps() {
        val ctor = rules.single { it.target == NEURON_EVENT_CTOR }
        val stored = mapOf(
            "error_stack" to "java.lang.NullPointerException\n\tat a.b(c.java:1)",
            "page_history" to history,
            "extra_webview_url" to "https://m.bilibili.com/a",
            "deeplink" to "bilibili://video/BV1",
            "bus_extended_fields" to bizExt,
            "last_activity" to "tv.danmaku.bili.MainActivityV2",
        )
        fun queued(event: String) = Call(listOf("log", event, 0, 1, stored, null, null), Void.TYPE)

        val (outcome, blocked) = ctor.run(queued("infra.xcrash"))

        val sent = stored + mapOf(
            "page_history" to "",
            "extra_webview_url" to "",
            "deeplink" to "",
            "bus_extended_fields" to """{"infra":{"deeplink":"","crash_tribe_bundles":"x:1"}}""",
        )
        assertEquals(Outcome.Rewrite(listOf("log", "infra.xcrash", 0, 1, sent, null, null)) to 0L, outcome to blocked)
        assertEquals(history, stored["page_history"])
        assertEquals(Outcome.Rewrite(listOf("log", "infra.crash", 0, 1, sent, null, null)), ctor.decide(queued("infra.crash")))
        assertEquals(Outcome.Proceed, ctor.decide(queued("main.homepage.click")))
    }

    @Test
    fun aCrashEventWithNothingToBlankPassesUnchanged() {
        val ctor = rules.single { it.target == NEURON_EVENT_CTOR }
        val clean = mapOf("page_history" to "", "deeplink" to "", "error_stack" to "x", "bus_extended_fields" to """{"infra":{"deeplink":""}}""")
        assertEquals(Outcome.Proceed, ctor.decide(Call(listOf("log", "infra.crash", 0, 1, clean, null, null), Void.TYPE)))
    }

    @Test
    fun sensitiveAttachmentsAreSkippedWithoutEditingTheOriginal() {
        val file = File.createTempFile("tombstone", ".java.xcrash")
        val upload = rule("blcrash.b", "i")
        fun result() = upload.decide(Call(listOf(mapOf("log_path" to file.path)), Void.TYPE))
        try {
            file.writeText("java stacktrace: 堆栈")
            assertEquals(Outcome.Proceed, result())
            for (marker in listOf("PageHistory:", "extra_webview_url:", bizExt)) {
                val bytes = ("x".repeat(8190) + marker + "\nsecret").toByteArray()
                file.writeBytes(bytes)
                assertEquals(Outcome.Return(null), result())
                assertArrayEquals(bytes, file.readBytes())
            }
        } finally {
            file.delete()
        }
        assertEquals(Outcome.Return(null), result())
        assertEquals(Outcome.Proceed, upload.decide(Call(listOf(emptyMap<String, String>()), Void.TYPE)))
    }

    @Test
    fun crashLogGetsACleanCopyOnlyForCrashReport() {
        val log = rule("LifeEventLog", "report")
        val map = mapOf("deeplink" to "secret", "stack" to "keep")
        fun result(name: String) = log.decide(Call(listOf(name, map), Void.TYPE))
        assertEquals(Outcome.Rewrite(listOf("CrashReport", map + ("deeplink" to ""))), result("CrashReport"))
        assertEquals(Outcome.Proceed, result("Other"))
        assertEquals("secret", map["deeplink"])
    }

    @Test
    fun aFreshCrashEventGoesOutWithoutTheLastRoute() {
        val map = mapOf("deeplink" to "bilibili://video/1", "error_stack" to "keep")
        for (name in listOf("trackCrash", "trackXCrash", "trackXCrashInCurrentProcess")) {
            val track = rule("Neurons", name)
            assertEquals(name, Outcome.Rewrite(listOf(map + ("deeplink" to ""), null)), track.decide(Call(listOf(map, null), Void.TYPE)))
            assertEquals(name, Outcome.Proceed, track.decide(Call(listOf(map - "deeplink", null), Void.TYPE)))
        }
    }

    @Test
    fun originLogLosesTheSectionsToo() {
        val log = "Crash type: 'native'\n\nPageHistory:\n$history\nlogcat:\nI/x: y"
        assertEquals("Crash type: 'native'\n\nPageHistory:\n\nlogcat:\nI/x: y", withoutNavigation(mapOf("origin_log" to log))?.get("origin_log"))
    }
}
