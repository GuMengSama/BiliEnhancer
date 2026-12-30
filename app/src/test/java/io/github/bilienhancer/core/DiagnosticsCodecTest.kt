package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsCodecTest {
    private val sample = Diagnostics(
        process = "tv.danmaku.bili",
        host = "9.21.0 (9210300)",
        apk = "/data/app/~~x/tv.danmaku.bili-y/base.apk",
        config = "defaults (UnsupportedOperationException: no remote)",
        answers = "0b7c6d6e-1111-4222-8333-944455556666",
        points = listOf(
            PointReport("moss", PointStatus.Installed(Locator.NAME), 42),
            PointReport("a.B.n()", PointStatus.Installed(Locator.FINGERPRINT), 3),
            PointReport("rest", PointStatus.NotFound("method success(Object, Response)"), 0),
            PointReport("kotlinx", PointStatus.InstallFailed("IllegalStateException: a\tb\nc %41", Locator.FINGERPRINT), Long.MAX_VALUE),
            PointReport("a.B\$C.m(int,java.lang.String)", PointStatus.Pending, 0),
        ),
        features = listOf(
            FeatureReport("trace", HookStatus.Off),
            FeatureReport("splash", HookStatus.Active(7)),
            FeatureReport("hooks", HookStatus.Unhooked(listOf("moss", "a.B\$C.m(int,java.lang.String)"))),
            FeatureReport("nothing", HookStatus.Unhooked(emptyList())),
            FeatureReport("pop", HookStatus.Failed("IllegalStateException: boom\r\n%25 \t end")),
            FeatureReport("later", HookStatus.NotApplicable),
        ),
        started = 1_796_891_962_124,
        startedWith = mapOf("splash" to "on", "bar" to "on 1f"),
        elsewhere = listOf(
            ProcessFaults("tv.danmaku.bili:web", emptyList(), listOf(FeatureReport("pop", HookStatus.Failed("IllegalStateException: web")))),
            ProcessFaults(
                "tv.danmaku.bili:download",
                listOf(PointReport("a.B.n()", PointStatus.NotFound("gone", scanned = true), 0)),
                listOf(FeatureReport("hooks", HookStatus.Unhooked(listOf("a.B.n()")))),
                listOf(Thrown("start", "Error: x", listOf("at a.b(BiliEnhancerHost:3)"), 5)),
            ),
        ),
        module = "1.2.0 (5) abc1234",
        rules = listOf(
            RuleReport("splash", 0, "moss a.B/C", 3, null, 7),
            RuleReport("splash", 1, "method a.B.n", 2, 1, 0, "needs other"),
        ),
        thrown = listOf(
            Thrown("feature pop", "IllegalStateException: boom\r\n%25 \t end", listOf("at a.b(BiliEnhancerHost:1)", "Caused by: x.Y: z"), 1_796_891_962_999),
            Thrown("start counts", "Error: y", emptyList(), 1_796_891_962_125),
        ),
    )

    @Test
    fun roundTripsAllStatusesAndEscapesEmbeddedNewlines() {
        val lines = DiagnosticsCodec.encode(sample)
        for (line in lines) assertTrue(line, '\n' !in line && '\r' !in line)
        assertEquals(sample, DiagnosticsCodec.decode(lines))
    }

    @Test
    fun skipsMalformedLinesAndKeepsTheRest() {
        val decoded = DiagnosticsCodec.decode(
            listOf(
                DiagnosticsCodec.HEADER,
                null,
                "",
                "garbage",
                "point\tmoss\tinstalled",
                "point\tmoss\tunknown-state\t\t1",
                "point\ta\tinstalled\t\t1\t",
                "point\tb\tinstalled\t\t1\tMAGIC",
                "point\tc\tinstallfailed\twhy\t1\t",
                "point\tmoss\tinstalled\t\tNaN\tNAME",
                "point\tmoss\tinstalled\t\t1\tNAME\textra",
                "point\tgood\tnotfound\tno such class\t3\t",
                "feature\tx\tactive\tNaN",
                "feature\tx\tweird\t",
                "feature\tx\tmissing\tmoss: gone",
                "info\tprocess",
                "info\tunknown\tvalue",
                "x\ty\tz",
                "feature\tgood\tactive\t3",
            ),
        )!!
        assertEquals(listOf(PointReport("good", PointStatus.NotFound("no such class"), 3)), decoded.points)
        assertEquals(listOf(FeatureReport("good", HookStatus.Active(3))), decoded.features)
        assertEquals("", decoded.process)
    }

    @Test
    fun boundsLinesFieldsAndLineCount() {
        val long = "a".repeat(DiagnosticsCodec.MAX_LINE_LENGTH + 1)
        val medium = "b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH + 500)
        val lines = ArrayList<String?>()
        lines.add(DiagnosticsCodec.HEADER)
        lines.add("feature\tlong\tfailed\t$long")
        lines.add("feature\tmedium\tfailed\t$medium")
        lines.add("point\tlong\tnotfound\t$long\t0\t")
        lines.add("point\tmedium\tnotfound\t$medium\t0\t")
        repeat(DiagnosticsCodec.MAX_LINES * 2) { lines.add("feature\tf$it\toff\t") }
        val decoded = DiagnosticsCodec.decode(lines)!!
        assertEquals(DiagnosticsCodec.MAX_LINES - 3, decoded.features.size)
        assertEquals("medium", decoded.features[0].key)
        assertEquals(
            HookStatus.Failed("b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH)),
            decoded.features[0].status,
        )
        assertEquals(
            listOf(PointReport("medium", PointStatus.NotFound("b".repeat(DiagnosticsCodec.MAX_FIELD_LENGTH)), 0)),
            decoded.points,
        )
    }

    @Test
    fun aReportTooLongForOneCallLosesWholeErrorsFromTheEndAndSaysHowMany() {
        val frames = List(30) { "at " + "f".repeat(200) }
        val lines = DiagnosticsCodec.encode(sample.copy(thrown = List(40) { Thrown("feature f$it", "Error: $it", frames, 1) }))
        assertTrue(lines.sumOf { it.length + 1 } <= DiagnosticsCodec.MAX_CHARS)
        val decoded = DiagnosticsCodec.decode(lines)!!
        assertEquals(sample.points to sample.features, decoded.points to decoded.features)
        assertEquals(List(decoded.thrown.size) { "feature f$it" }, decoded.thrown.map { it.where })
        assertTrue(decoded.thrown.all { it.frames == frames })
        assertEquals(mapOf(DiagnosticsCodec.ERROR to 40 - decoded.thrown.size), decoded.omitted)
        assertTrue("${decoded.thrown.size}", decoded.thrown.size in 1..39)
    }

    private val full = sample.copy(
        origin = Origin("RUNRUNRUN222", "REPREPREP333", 7, 1_796_891_970_000),
        revision = "REV222",
        step = "ready",
        exit = RunExit.Known(ExitReason.ANR, 1_796_891_969_000),
        readOnly = true,
        branches = listOf(Branch("feed_ad", EventCode.FEED_NO_MATCH, 6, 10, 900)),
        moments = listOf(Moment(900, "sponsor_skip", EventCode.SPONSOR_LOOKUP, 1, 3)),
        events = listOf(
            EventRecord(EventCode.ADAPTER_PASSTHROUGH, EventSource(point = "moss"), 1000, 3, 900, 950, Thrown("moss", "IOException", listOf("at a.b(BiliEnhancerHost:9)"), 4)),
            EventRecord(EventCode.RULE_THROWN, EventSource("pop", 2, "a.B.n()"), 1, 5, 5),
        ),
        timings = listOf(Timing(Timing.Pass.FIRST, null, 12_345), Timing(Timing.Pass.FIRST, "moss", 11_000)),
        elsewhere = sample.elsewhere.map {
            it.copy(run = "WEBWEBWEB444", started = 1_796_891_000_000, module = "1.2.0 (5) x", config = "remote", revision = "REV222", branches = listOf(Branch("pop", EventCode.FEED_EMPTY, 1, 2, 2)), rules = listOf(RuleReport("pop", 1, "rest /x", 2, null, 0)), events = listOf(EventRecord(EventCode.POINT_NOT_FOUND, EventSource(point = "a.B.n()"), 1, 2, 2)))
        },
        omitted = mapOf(DiagnosticsCodec.EVENT to 3, DiagnosticsCodec.ANYTHING to null),
    )

    @Test
    fun everythingAddedSinceVersionThreeRoundTrips() {
        assertEquals(full, DiagnosticsCodec.decode(DiagnosticsCodec.encode(full)))
        val past = full.copy(exit = RunExit.Unknown(RunExit.Why.AMBIGUOUS))
        assertEquals(past, DiagnosticsCodec.decode(DiagnosticsCodec.encode(past)))
    }

    /** The decoder of 1.2.0 takes a line by its first field and its number of fields, and skips what it does not know. */
    @Test
    fun theLinesOfVersionThreeStayAsTheyWere() {
        val known = mapOf("info" to 3, "startedwith" to 3, "process" to 2, "point" to 6, "feature" to 4)
        val old = { d: Diagnostics -> DiagnosticsCodec.encode(d).drop(1).filter { it.substringBefore('\t') in known } }
        assertEquals(old(sample), old(full))
        for (line in old(full)) assertEquals(line, known[line.substringBefore('\t')], line.split('\t').size)
        val infos = old(full).filter { it.startsWith("info\t") }.map { it.split('\t')[1] }
        assertEquals(listOf("process", "host", "module", "apk", "config", "answers", "started"), infos)
    }

    @Test
    fun whatAnOlderReportDoesNotSayIsUnknownAndNotZero() {
        val old = DiagnosticsCodec.decode(listOf(DiagnosticsCodec.HEADER, "info\tprocess\ttv.danmaku.bili", "feature\tfeed_ad\tactive\t3", "cut"))!!
        assertEquals(listOf(null, null, null, null, null), listOf(old.origin, old.revision, old.step, old.exit, old.started))
        assertEquals(mapOf(DiagnosticsCodec.ANYTHING to null), old.omitted)
        assertEquals("still says so after another trip", old, DiagnosticsCodec.decode(DiagnosticsCodec.encode(old)))
        assertEquals(Health.UNKNOWN, old.health().first { it.feature.key == Features.FEED_AD }.health)
    }

    @Test
    fun damagedLinesAreCountedAndAnUnknownEventIsLeftOut() {
        val lines = DiagnosticsCodec.encode(full) + listOf("point\tx", "origin\tnot an id\tx\t1\t2", "exit\tnope\t", "event\ta\tFROM_THE_FUTURE\t\t\t\t1\t1\t1\t\t\t\t", "x".repeat(5000), "later\tkind")
        val decoded = DiagnosticsCodec.decode(lines)!!
        assertEquals(4, decoded.omitted[DiagnosticsCodec.DAMAGED])
        assertEquals(4, decoded.omitted[DiagnosticsCodec.EVENT])
        assertEquals(full, decoded.copy(omitted = full.omitted))
    }

    @Test
    fun aReportInChineseFitsItsBytesAndCuttingItAgainKeepsCounting() {
        val points = List(3000) { PointReport("类$it", PointStatus.NotFound("找不到".repeat(20)), 0) }
        val once = DiagnosticsCodec.encode(full.copy(points = points, elsewhere = emptyList(), omitted = emptyMap()))
        assertTrue(once.sumOf { it.toByteArray().size + 1 } <= DiagnosticsCodec.MAX_BYTES)
        assertTrue(once.sumOf { it.length + 1 } <= DiagnosticsCodec.MAX_CHARS)
        assertTrue(once.size <= DiagnosticsCodec.MAX_LINES)
        val decoded = DiagnosticsCodec.decode(once)!!
        assertEquals(3000, decoded.points.size + decoded.omitted.getValue(DiagnosticsCodec.POINT)!!)
        assertEquals("where it is from stays", full.origin, decoded.origin)
        assertEquals(decoded, DiagnosticsCodec.decode(DiagnosticsCodec.encode(decoded)))
        val again = DiagnosticsCodec.decode(DiagnosticsCodec.encode(decoded.copy(points = decoded.points + points)))!!
        assertEquals(decoded.points.size + 3000 + decoded.omitted.getValue(DiagnosticsCodec.POINT)!!, again.points.size + again.omitted.getValue(DiagnosticsCodec.POINT)!!)
    }

    @Test
    fun aFieldThatFillsItsLineWithEscapesIsShortenedInsteadOfLost() {
        val point = PointReport("a.B.n()", PointStatus.NotFound("\t%\n".repeat(3000)), 0)
        val decoded = DiagnosticsCodec.decode(DiagnosticsCodec.encode(sample.copy(points = listOf(point))))!!
        val reason = (decoded.points.single().status as PointStatus.NotFound).reason
        assertTrue(reason.length > 300 && point.status.let { (it as PointStatus.NotFound).reason }.startsWith(reason))
        assertEquals(mapOf(DiagnosticsCodec.TEXT to 1), decoded.omitted)
    }

    @Test
    fun aReportToShareSaysNothingOfTheInstallationAndKeepsWhatWorks() {
        val shared = sample.redacted()
        assertEquals(sample.points.map { it.id to it.calls }, shared.points.map { it.id to it.calls })
        assertEquals(sample.features.map { it.key }, shared.features.map { it.key })
        assertTrue(DiagnosticsCodec.encode(shared).none { "/data/app" in it })
        assertEquals(shared, DiagnosticsCodec.decode(DiagnosticsCodec.encode(shared)))
    }

    @Test
    fun onlyAStartThatFailedInThisRunCounts() {
        assertEquals(listOf("start counts"), sample.failedStarts.map { it.where })
        assertEquals(emptyList<Thrown>(), sample.copy(started = 1_796_891_962_126).failedStarts)
    }
}
