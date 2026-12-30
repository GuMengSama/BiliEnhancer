package io.github.bilienhancer.hook

import io.github.bilienhancer.core.BranchLog
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Ids
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.Origin
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.Thrown
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaultFileTest {
    private val dir: File = Files.createTempDirectory("faults").toFile()
    private val log = RecordingLogger()
    private val running = HashSet<Pair<Int, String>>()

    private fun file(process: String, pid: Int) = FaultFile(dir, process, log, pid) { id, name -> id to name in running }

    private fun failing(process: String) = ProcessFaults(process, emptyList(), listOf(FeatureReport("reward_ad", HookStatus.Failed("boom in $process"))))

    private fun report(process: String, run: String = "RUNRUN", started: Long = 0, thrown: List<Thrown> = emptyList(), features: List<FeatureReport> = failing(process).features) =
        Diagnostics(process, null, null, "remote", null, emptyList(), features, started = started, thrown = thrown, origin = Origin(run, Ids.next(), 1, started))

    private val boom = listOf(Thrown("feature f", "Error: x", listOf("at a.b(BiliEnhancerHost:3)"), 5))

    @Test
    fun theMainProcessReadsWhatEachOtherProcessSaved() {
        val main = file("bili", 1)
        file("bili:web", 2).save(report("bili:web", "WEBWEB"))
        file("bili:download", 3).save(report("bili:download", "DDDDDD"))
        assertEquals(listOf("bili:download" to "DDDDDD", "bili:web" to "WEBWEB").map { (process, run) -> failing(process).copy(run = run, started = 0, config = "remote") }, main.others(since = 0))
        file("bili:web", 4).save(report("bili:web", "WEBWEC", features = emptyList()))
        assertEquals("the healthy one has no broken feature left", emptyList<FeatureReport>(), main.others(since = 0).last().features)
    }

    @Test
    fun aRunFromBeforeTheRestartIsCurrentOnlyWhileItsProcessLives() {
        file("bili:pushservice", 7).save(report("bili:pushservice"))
        val later = System.currentTimeMillis() + 60_000
        val main = file("bili", 8)
        assertEquals(emptyList<ProcessFaults>(), main.others(later))
        assertEquals(listOf("RUNRUN" to null), main.past(later).map { it.report.origin?.run to it.next })
        assertFalse(main.hasCompany())
        running += 7 to "bili:pushservice"
        assertEquals(listOf("RUNRUN"), main.others(later).map { it.run })
        assertEquals(emptyList<Any>(), main.past(later))
        assertTrue(main.hasCompany())
    }

    @Test
    fun aRestartSetsTheLastRunAsideUntilItArrived() {
        file("bili", 1).apply {
            rotate(100)
            save(report("bili", "RUN2", 100, boom))
        }
        val next = file("bili", 2)
        next.rotate(900)
        next.save(report("bili", "RUN3", 900, features = emptyList()))
        next.rotate(900)
        val past = next.past(since = 900).single()
        assertEquals(listOf("RUN2", 1, 900L), listOf(past.report.origin?.run, past.pid, past.next))
        assertEquals(boom, past.report.thrown)
        assertEquals("not told yet", 1, file("bili", 3).past(since = 900).size)
        next.settle(past)
        assertEquals(emptyList<Any>(), next.past(since = 900))
    }

    @Test
    fun ofManyRestartsTheLastRunAndTheLastWithAFaultStay() {
        for (n in 2..6) file("bili", n).apply {
            rotate(n * 100L)
            save(report("bili", "RUN$n", n * 100L, if (n == 3) boom else emptyList(), emptyList()))
        }
        val main = file("bili", 9).apply { rotate(900) }
        main.prune()
        assertEquals(listOf("RUN3", "RUN6"), main.past(since = 900).map { it.report.origin?.run })
        main.prune(System.currentTimeMillis() + 49 * 3_600_000L)
        assertEquals("nothing is kept for longer than two days", emptyList<Any>(), main.past(since = 900))
    }

    @Test
    fun aFileFromAnOlderModuleOrADamagedOneDoesNoHarm() {
        File(dir, "faults-bili").writeText("12\n" + DiagnosticsCodec.encode(Diagnostics("bili", null, null, "", null, emptyList(), emptyList(), thrown = boom)).joinToString("\n"))
        File(dir, "faults-bili:web").writeText("garbage")
        val main = file("bili", 2).apply { rotate(100) }
        assertEquals(boom, main.past(since = 100).single().report.thrown)
        assertEquals(emptyList<ProcessFaults>(), main.others(since = 0))
    }

    @Test
    fun aDiskThatCannotBeWrittenIsSaidOnceAndNothingBreaks() {
        val blocked = File(dir, "a-file").apply { writeText("") }
        val tasks = ArrayList<Pair<Long, () -> Unit>>()
        var startup = 4_000L
        val record = RunRecord(FaultFile(blocked, "bili", log, 1) { _, _ -> true }, log, { delay, task -> tasks.add(delay to task) }, startup = { startup }) { report("bili") }
        repeat(1000) { record.changed() }
        assertEquals("one write for all of them, once the host has started", listOf(4000L), tasks.map { it.first })
        startup = -1
        repeat(5) {
            record.changed()
            tasks.removeAt(0).second()
        }
        assertEquals(1, log.warns.size)
        repeat(3) { record.changed(urgent = true) }
        assertEquals(listOf(0L), tasks.map { it.first })
    }

    @Test
    fun whatIsOnlyCountedIsSavedSeldomAndReachesTheNextRun() {
        val tasks = ArrayList<Pair<Long, () -> Unit>>()
        var now = 0L
        lateinit var record: RunRecord
        val branches = BranchLog({ now }) { record.counted() }
        val own = file("bili", 1)
        record = RunRecord(own, log, { delay, task -> tasks.add(delay to task) }, startup = { -1 }) { report("bili", "RUNAAA", 100).copy(branches = branches.branches(), moments = branches.moments()) }
        repeat(500) {
            now += 10
            branches.note("feed_ad", EventCode.FEED_NO_MATCH, 1, 0)
        }
        assertEquals("one write for all of them", listOf(5000L), tasks.map { it.first })
        tasks.single().second()
        own.rotate(started = System.currentTimeMillis() + 1000)
        val past = file("bili", 2).past(since = Long.MAX_VALUE).single().report
        assertEquals(500L, past.branches.single().count)
        assertEquals(500L, past.moments.sumOf { it.count })
    }

    @Test
    fun whatIsWrittenWhileTheHostStartsNeverReplacesAFullReport() {
        val tasks = ArrayList<() -> Unit>()
        val file = file("bili", 1)
        val record = RunRecord(file, log, { _, task -> tasks.add(task) }, startup = { 4_000 }) { report("bili", "RUN2", 100, boom) }
        fun kept() = file("web", 2).past(since = Long.MAX_VALUE).single().report
        record.saveStart(report("bili", "RUN2", 100, emptyList()))
        assertEquals(emptyList<Thrown>(), kept().thrown)
        record.changed(urgent = true)
        tasks.single()()
        record.saveStart(report("bili", "RUN2", 100, emptyList()))
        assertEquals(boom, kept().thrown)
    }

    @Test
    fun aRuleThatThrowsOrAPointThatIsGoneIsAFaultButAPointLeftOutOnPurposeIsNot() {
        val here = MethodRef("a.Here", "m")
        val leftOut = MethodRef("a.Elsewhere", "m")
        val feature = Feature("f", "t", category = Category.HOME, defaultOn = true, rules = listOf(Rule.Method(here) { error("boom") }, Rule.Method(leftOut) { error("never") }))
        val router = Router(listOf(feature), Config(listOf(feature)), log)
        fun faults(status: PointStatus) = faultsIn("bili:web", router, listOf(feature), listOf(PointReport(here.id, status, 0)))
        val installed = PointStatus.Installed(Locator.NAME)
        assertEquals(Triple(emptyList<PointReport>(), emptyList<FeatureReport>(), emptyList<Thrown>()), faults(installed).let { Triple(it.points, it.features, it.thrown) })
        assertEquals("what it leaves out on purpose has no rule here", listOf(0), faults(installed).rules.map { it.number })
        val gone = PointStatus.NotFound("gone")
        assertEquals(
            listOf(PointReport(here.id, gone, 0)) to listOf(FeatureReport("f", HookStatus.Unhooked(listOf(here.id)))),
            faults(gone).let { it.points to it.features },
        )
        var told = 0
        router.onFail = { told++ }
        repeat(2) { router.decide(here, Call(emptyList(), Any::class.java)) }
        assertEquals("told once", 1, told)
        assertEquals(listOf(FeatureReport("f", HookStatus.Failed("IllegalStateException: boom"))), faults(installed).features)
    }
}
