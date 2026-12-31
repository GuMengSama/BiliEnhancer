package io.github.bilienhancer.app

import android.app.Application
import io.github.bilienhancer.core.Branch
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventRecord
import io.github.bilienhancer.core.EventSource
import io.github.bilienhancer.core.ExitReason
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.Moment
import io.github.bilienhancer.core.Origin
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.Program
import io.github.bilienhancer.core.Region
import io.github.bilienhancer.core.RuleReport
import io.github.bilienhancer.core.RunExit
import io.github.bilienhancer.core.Samples
import io.github.bilienhancer.core.Samples.STARTED
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.Thrown
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LogTextTest {
    private val link = linkTo("REVAAA")

    private fun linkTo(revision: String?, on: Map<String, Boolean> = mapOf(Features.FEED_AD to true), texts: Map<String, String> = emptyMap()) =
        Link.Connected(FrameworkInfo("LSPosed", "2.2.3", 102), on, texts = texts, revision = revision)

    private fun log(
        now: Diagnostics?, vararg past: Diagnostics, link: Link = this.link, asked: Asked = Asked.ANSWERED, app: List<AppLog.Run> = emptyList(), at: Long = STARTED + 120_000,
    ) = LogText.of(LogSource(at, link, asked, now?.let { StoredReport(it, STARTED + 61_000) }, past.map { StoredReport(it, STARTED) }, app))

    private fun String.has(vararg parts: String) = apply { for (part in parts) assertTrue("$part in\n$this", part in this) }

    private fun String.lacks(vararg parts: String) = apply { for (part in parts) assertFalse("$part in\n$this", part in this) }

    private fun String.section(title: String): String {
        if (title == "Summary") return substringBefore("\n\n[")
        has("[$title]")
        return substringAfter("[$title]\n").substringBefore("\n\n[")
    }

    /** A run that crashed an hour before [Samples.normal] started. */
    private fun crashed(thrown: List<Thrown> = Samples.ruleThrew().thrown) = Samples.ruleThrew().copy(
        started = STARTED - 3_600_000, thrown = thrown.map { it.copy(at = STARTED - 3_595_000) }, origin = Origin("RUNOLD", "RPTOLD", 4, STARTED - 3_000_000),
        exit = RunExit.Known(ExitReason.CRASH, STARTED - 2_990_000),
    )

    @Test
    fun withoutAnyReportItIsStillALogAndSaysWhatIsUnknown() {
        log(null, asked = Asked.NO_ANSWER).has("snapshot=NONE", "request=NO_ANSWER", "state=UNKNOWN", "loaded=?", "NO_HOST_REPORT", "LSPosed 2.2.3", "previous=NONE").lacks("runs=0", "state=OK")
        log(null, link = Link.Disconnected, asked = Asked.OFFLINE).has("request=OFFLINE", "framework=OFFLINE").lacks("[Settings]")
    }

    @Test
    fun onlyAnAnswerToThisRequestMakesTheSnapshotOneOfNow() {
        log(Samples.normal()).has("snapshot=LIVE request=ANSWERED age=60s").lacks("snapshot=CACHED", "request=OFFLINE")
        for (asked in listOf(Asked.NO_ANSWER, Asked.NOT_SENT, Asked.OFFLINE)) log(Samples.normal(), asked = asked).has("request=$asked", "age=60s", "snapshot=CACHED")
    }

    @Test
    fun theCrashOfTheLastRunIsApartFromTheHealthyRunThatFollowed() {
        val text = log(Samples.normal(), crashed())
        text.section("Summary").has("state=OK", "previous=CRASH", "first=feed_ad/ClassCastException")
        text.section("Faults").has("R2 previous main", "ClassCastException", "at a.b.c(BiliEnhancerHost:41)").lacks("R1 latest", "java.lang.String")
        text.has("[R1 latest main]", "[R2 previous main]")
        assertTrue("the exit is before the start that followed", text.section("Timeline | ms relative to export").lines().let { l -> l.indexOfFirst { "R2 EXIT CRASH" in it } in 0 until l.indexOfFirst { "R1 START main" in it } })
    }

    @Test
    fun anEarlierInstallErrorComesBeforeALaterException() {
        val earlier = EventRecord(EventCode.HOOK_INSTALL_FAILED, EventSource(point = "moss"), 1, 800, 800)
        val past = crashed()
        log(Samples.normal(), past.copy(events = past.events + earlier)).section("Summary").has("first=HOOK_INSTALL_FAILED")
    }

    @Test
    fun aTraceSaysWhichMappingUndoesItAndIsPrintedOnce() {
        val again = Samples.ruleThrew().let { it.copy(thrown = it.thrown + it.thrown.map { t -> t.copy(at = t.at + 9000) }) }
        val text = log(again, crashed()).has("build=${Samples.MODULE} mapping=${Program.HOST.mapping}", "count=2 last=", "  trace=S1\n", "RULE_THROWN")
        assertEquals(1, text.split("at a.b.c(BiliEnhancerHost:41)").size - 1)
    }

    @Test
    fun aFaultOfAnotherProcessIsToldAsItsOwnWithItsBuildAndSettings() {
        val web = Samples.onlyASubprocess().let { all -> all.copy(elsewhere = all.elsewhere.map { it.copy(module = "1.1.0 (3) abc3210", config = "remote", revision = "REVOLD", started = STARTED + 1_000) }) }
        log(web).has("R2 latest :web", "IllegalStateException", "[R2 latest :web]", "build=1.1.0 (3) abc3210", "revision=DIFFERENT", "reward_ad PARTIAL", "R2 START :web")
    }

    @Test
    fun whatTheModuleDidIsCountedAndPutInOrder() {
        val seen = listOf(EventCode.SPONSOR_LOOKUP, EventCode.SPONSOR_SKIP_DECIDED, EventCode.SPONSOR_SEEK_DONE).mapIndexed { i, code -> Moment(20_000L + i * 1000, Features.SPONSOR_SKIP, code, 1, 7) }
        val run = Samples.normal().copy(
            features = Samples.statuses(Features.FEED_AD to HookStatus.Active(12), Features.SPONSOR_SKIP to HookStatus.Active(1)),
            branches = listOf(Branch(Features.FEED_AD, EventCode.FEED_REWRITTEN, 2, 1, 2), Branch(Features.FEED_AD, EventCode.FEED_CARDS_REMOVED, 3, 1, 2)) + seen.map { Branch(it.feature, it.code, 1, it.at, it.at) },
            moments = seen,
        )
        val text = log(run).has("FEED_REWRITTEN=2", "SPONSOR_SEEK_DONE=1", "FEED_CARDS_REMOVED=3", "hooks=${run.points.size}/${run.points.size}", "runs=14")
        val order = text.section("Timeline | ms relative to export").lines().filter { "op=7" in it }.map { it.substringAfter("R1 ").substringBefore(" ") }
        assertEquals(seen.map { it.code.name }, order)
        text.lacks("[Faults]")
    }

    @Test
    fun whatRecoveredIsNoFault() {
        val run = Samples.normal().copy(events = listOf(EventRecord(EventCode.POINT_NOT_FOUND, EventSource(point = "moss"), 3, 100, 200, recovered = 5_000)))
        log(run, run.copy(origin = Origin("RUNOLD", "RPTOLD", 1, STARTED), started = STARTED - 9)).has("POINT_NOT_FOUND hook=moss RECOVERED", "previous=UNKNOWN", "state=OK").lacks("errors=", "first=")
    }

    @Test
    fun anOldReportHasUnknownsAndNoZeros() {
        log(DiagnosticsCodec.decode(Samples.OLD_LINES)!!).has("report=LEGACY", "runs=?", "feed_ad UNKNOWN", "config=UNCONFIRMED").lacks("runs=0", "items=0")
    }

    @Test
    fun anotherBuildAndSettingsNotReadYetAreSaid() {
        log(Samples.normal(revision = "REVZZZ")).has("config=OUTDATED", "build=MISMATCH", "loaded=${Samples.MODULE}", "revision=DIFFERENT")
        val expected = if (LogText.INSTALLED.endsWith(" local")) "build=UNVERIFIED" else "build=MATCH"
        log(Samples.normal().copy(module = LogText.INSTALLED)).has(expected, "config=APPLIED")
        log(Samples.normal().copy(config = "defaults")).has("config=DEFAULTS")
    }

    @Test
    fun theOverviewDoesNotCallIncompleteStartsOrUnresolvedFailuresHealthy() {
        log(Samples.normal().copy(step = "config")).section("Summary").has("state=START_INCOMPLETE").lacks("state=OK")
        val warning = EventRecord(EventCode.ADAPTER_PASSTHROUGH, EventSource(), 1, 100, 100)
        log(Samples.normal().copy(events = listOf(warning))).section("Summary").has("state=WARN").lacks("state=OK")
    }

    @Test
    fun whatIsMissingIsSaid() {
        log(Samples.normal().copy(omitted = mapOf(DiagnosticsCodec.EVENT to 3)), crashed().copy(exit = RunExit.Unknown(RunExit.Why.UNSUPPORTED), step = "config"))
            .has("omitted=event:3", "REPORT_INCOMPLETE", "UNKNOWN(UNSUPPORTED)", "stage=config", "unreported=")
    }

    /** Every text a sender could fill, each with something that must not go out. */
    @Test
    fun nothingPrivateGoesOutWhateverFieldItIsIn() {
        val bad = "Authorization: Bearer s3cr3tPART https://space.bilibili.com/12345678 https://my.own.example/a?token=abc /data/user/0/x/家 BV1xx411c7mD me@example.org"
        val thrown = Thrown(bad, bad, listOf("at a.b.c(BiliEnhancerHost:41)", bad, "Caused by: a.B: $bad"), STARTED + 5)
        val events = listOf(EventRecord(EventCode.POINT_NOT_FOUND, EventSource(bad, 1, bad), 2, 1, 2_000, error = thrown), EventRecord(EventCode.LINK_FAILED, EventSource(point = bad), 2, 1, 2, recovered = 4))
        val points = listOf(PointReport(bad, PointStatus.NotFound(bad), 0), PointReport(bad, PointStatus.Installed(Locator.NAME), 3))
        val rules = listOf(RuleReport(Features.FEED_AD, 0, bad, 1, 1, 1, bad))
        val features = Samples.statuses(Features.FEED_AD to HookStatus.Failed(bad), Features.SPLASH_AD to HookStatus.Unhooked(listOf(bad)))
        val run = Samples.normal().copy(
            host = bad, apk = bad, config = bad, answers = bad, module = bad, step = bad, points = points, features = features, rules = rules, thrown = listOf(thrown), events = events,
            branches = listOf(Branch(bad, EventCode.FEED_EMPTY, 1, 1, 1)), moments = listOf(Moment(1, bad, EventCode.FEED_EMPTY, 1)), omitted = mapOf(bad to 1),
            elsewhere = listOf(ProcessFaults(bad, points, features, listOf(thrown), rules, events, "RUNWEB", listOf(Branch(bad, EventCode.FEED_EMPTY, 1, 1, 1)), listOf(Moment(1, bad, EventCode.FEED_EMPTY, 1)), STARTED, bad, bad, "REVAAA")),
        )
        val keywords = Features.byKey(Features.FEED_KEYWORD)!!
        val typed = Link.Connected(
            FrameworkInfo(bad, bad, 1), mapOf(Features.REGION_UNLOCK to true, keywords.key to true, Features.FEED_AD to true),
            texts = mapOf(Region.TH.server.key to "my.own.example", keywords.allSettings.first().key to "private word\nother"), revision = "REVAAA",
        )
        val past = run.copy(origin = Origin("RUNOLD", "RPTOLD", 1, STARTED), started = STARTED - 9_000, exit = RunExit.Known(ExitReason.ANR, STARTED - 1))
        val text = log(run, past, link = typed, app = listOf(AppLog.Run(STARTED, events)))
        text.lacks("s3cr3tPART", "Bearer", "12345678", "my.own.example", "token=abc", "/data/user/0/x", "家", "BV1xx", "example.org", "://", "private word", "nonce", "\t")
        text.has("at a.b.c(BiliEnhancerHost:41)", "${Region.TH.server.key}=set", "${keywords.allSettings.first().key}=2")
    }

    @Test
    fun onlyEnglishFieldsAndLocalAliasesSurviveAcrossAllRuns() {
        val alias = "HiddenAlias"
        val message = "IOException: $alias 用户名\n[Injected]\r\tUID 12345"
        val error = Thrown("feature feed_ad", message, listOf(
            "at a.b.c(BiliEnhancerHost:12)", "at third.party.$alias(External.kt:43)",
            "at email@example.com(BiliEnhancerUi:1)", "at auth.token1234(BiliEnhancerHost:9)",
            "Caused by: java.lang.IllegalStateException: $alias",
        ), STARTED + 100)
        val event = EventRecord(EventCode.SCAN_FAILED, EventSource(alias, point = alias), 1, 90, 90, error = error)
        val run = Samples.normal().copy(
            thrown = listOf(error), events = listOf(event), step = alias, config = alias, host = alias, module = alias,
            rules = listOf(RuleReport(Features.FEED_AD, 0, alias, 1, null, 2, alias)),
            points = listOf(PointReport(alias, PointStatus.InstallFailed(message, Locator.NAME), 0)),
            elsewhere = listOf(ProcessFaults(alias, emptyList(), emptyList(), listOf(error), run = alias, config = alias)),
        )
        val text = log(run, crashed(listOf(error)), link = Link.Connected(FrameworkInfo(alias, "10.0.0.1", 102), emptyMap(), revision = alias), app = listOf(AppLog.Run(STARTED, listOf(event))))
        text.has("IOException", "Caused by: IllegalStateException", "at a.b.c(BiliEnhancerHost:12)", "R1 latest main", "A1 module")
        text.lacks(alias, "用户名", "Injected", "UID", "token1234", "example.com", "10.0.0.1", "RUNAAA", "RUNOLD", "REVAAA", "RPT", STARTED.toString())
        assertTrue(text.all { it == '\n' || it in ' '..'~' })
    }

    @Test
    fun inactiveHooksAndDefaultOptionsAreSummarized() {
        val normal = Samples.normal()
        val report = normal.copy(points = normal.points.map { it.copy(calls = 0L) })
        val text = log(report, link = linkTo("REVAAA", mapOf(Features.FEED_AD to true, Features.SPONSOR_SKIP to true)))
        text.has("hooks=1/1", "feed_ad RAN", "runs=14").lacks("rule feed_ad#0", "hook PegasusResponse", "sponsor_categories=", "sponsor_skip_prompt=")
    }

    @Test
    fun aStartThatFailedIsTheFirstThingToldWithItsTrace() {
        val thrown = Thrown("start", "IllegalStateException: boom", listOf("at y1.a(BiliEnhancerHost:12)"), STARTED + 10)
        val text = log(Samples.normal().copy(apk = "/data/app/x/base.apk", points = emptyList(), features = emptyList(), thrown = listOf(thrown)))
        text.has("state=START_FAILED").lacks("/data/app").section("Faults").has("start IllegalStateException", "at y1.a(BiliEnhancerHost:12)")
    }

    @Test
    fun aLogCutToItsSizeStillShowsTheFirstFaultOfTheLastRun() {
        val many = List(300) { i -> Thrown("feature f$i", "IllegalStateException: now $i ${"长".repeat(80)}", List(30) { "at x.y$i.z$it(BiliEnhancerHost:$it)" }, STARTED + i) }
        val points = List(3000) { PointReport("com.bilibili.some.very.long.package.name.Type$it.method(java.lang.String)", PointStatus.NotFound("gone ".repeat(50)), 0) }
        val events = List(3000) { EventRecord(EventCode.POINT_NOT_FOUND, EventSource(point = "p$it"), 1, 1, 1) }
        val first = Thrown("feature feed_ad", "ClassCastException: the first one", listOf("at first.fault.here(BiliEnhancerHost:1)"), 0)
        val text = log(Samples.normal().copy(thrown = many, points = points, events = events), crashed(listOf(first) + many).copy(points = points, events = events))
        assertTrue("${text.toByteArray().size}", text.toByteArray().size <= LogText.MAX_BYTES)
        text.section("Summary").has("first=feed_ad/ClassCastException")
        text.section("Faults").has("ClassCastException", "at first.fault.here(BiliEnhancerHost:1)", "IllegalStateException")
        text.has("[truncated lines=")
    }

    @Test
    fun aWriteTheModuleAppNeverGotIsAFaultAndTheSettingsHooksHaveNames() {
        val lost = EventRecord(
            EventCode.CONFIG_NOT_DELIVERED, EventSource(), 3, 20_000, 26_000,
            error = Thrown("送达", "IllegalArgumentException: Unknown authority ${Contract.CONFIG_AUTHORITY}", emptyList(), STARTED + 20_000),
        )
        val run = Samples.normal().copy(events = listOf(lost), points = SettingsPoints.all.map { PointReport(it.id, PointStatus.Installed(Locator.NAME), 1) })
        val text = log(run).has("hook BLRouter.routeTo(", "hook WatermarkSettingsPrefFragment.onCreatePreferences(").lacks("hook ?")
        text.section("Summary").has("state=WARN")
        text.section("Faults").has("CONFIG_NOT_DELIVERED count=3 last=+26000ms IllegalArgumentException")
    }

    @Test
    fun everyHostStartStepIsNamedInExportedLogs() {
        val source = File("src/main/java/io/github/bilienhancer/hook/HostRuntime.kt").also {
            assertTrue("run from the module directory: ${it.absolutePath}", it.isFile)
        }.readText()
        val startSteps = Regex("""\bstep\("([^"]+)"\)""").findAll(source).map { it.groupValues[1] }.toList()
        assertTrue("expected step(...) calls in HostRuntime.kt", startSteps.isNotEmpty())
        for (name in startSteps) {
            val expected = name.replace(' ', '_')
            assertEquals("step $name missing from LogFields.steps", expected, LogFields.step(name))
            assertEquals("start.$expected", LogFields.location(Thrown("start $name", "IllegalStateException: boom", emptyList(), STARTED)))
        }
        assertEquals(Diagnostics.READY, LogFields.step(Diagnostics.READY))
    }

    /** Writes a made-up log for whoever wants to see one. */
    @Test
    fun aSampleCanBeKept() {
        val folder = System.getenv("BILI_SCREENS") ?: return
        val on = listOf(Features.FEED_AD, Features.REWARD_AD, Features.SPONSOR_SKIP)
        val base = Samples.onlyASubprocess().copy(features = Samples.statuses(*on.map { it to HookStatus.Active(0) as HookStatus }.toTypedArray()))
        val moments = listOf(
            Moment(8_000, Features.FEED_AD, EventCode.FEED_CARDS_SEEN, 20), Moment(8_000, Features.FEED_AD, EventCode.FEED_CARDS_REMOVED, 2), Moment(8_000, Features.FEED_AD, EventCode.FEED_REWRITTEN, 1),
            Moment(31_000, Features.SPONSOR_SKIP, EventCode.SPONSOR_LOOKUP, 1, 1), Moment(31_600, Features.SPONSOR_SKIP, EventCode.SPONSOR_FOUND, 1, 1),
            Moment(31_600, Features.SPONSOR_SKIP, EventCode.SPONSOR_DURATION_MATCHED, 1, 1), Moment(31_600, Features.SPONSOR_SKIP, EventCode.SPONSOR_AUTO, 1, 1),
            Moment(44_000, Features.SPONSOR_SKIP, EventCode.SPONSOR_SKIP_DECIDED, 1, 1), Moment(44_050, Features.SPONSOR_SKIP, EventCode.SPONSOR_SEEK_DONE, 1, 1),
        )
        val now = base.copy(moments = moments, branches = moments.map { Branch(it.feature, it.code, it.count, it.at, it.at) })
        File(folder, "sample-log.txt").writeText(log(now, crashed(), link = linkTo("REVAAA", on.associateWith { true })))
    }
}
