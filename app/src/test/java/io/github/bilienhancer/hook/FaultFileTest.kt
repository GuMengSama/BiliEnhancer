package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.FeatureReport
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.PointReport
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.ProcessFaults
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.Rule
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class FaultFileTest {
    private val dir: File = Files.createTempDirectory("faults").toFile()
    private val log = RecordingLogger()
    private val running = HashSet<Pair<Int, String>>()

    private fun file(process: String, pid: Int) = FaultFile(dir, process, log, pid) { id, name -> id to name in running }

    private fun failing(process: String) = ProcessFaults(process, emptyList(), listOf(FeatureReport("reward_ad", HookStatus.Failed("boom in $process"))))

    @Test
    fun eachProcessKeepsItsOwnFaultsUntilItStartsWithoutThem() {
        val main = file("bili", 1)
        val web = file("bili:web", 2)
        web.save(failing("bili:web"))
        file("bili:download", 3).save(failing("bili:download"))
        assertEquals(listOf(failing("bili:download"), failing("bili:web")), main.others(since = 0))
        file("bili:web", 4).save(null)
        assertEquals(listOf(failing("bili:download")), main.others(since = 0))
    }

    @Test
    fun aFaultFromBeforeTheRestartCountsOnlyWhileItsProcessLives() {
        file("bili:pushservice", 7).save(failing("bili:pushservice"))
        val later = System.currentTimeMillis() + 60_000
        val main = file("bili", 8)
        assertEquals(emptyList<ProcessFaults>(), main.others(later))
        running += 7 to "bili:pushservice"
        assertEquals(listOf(failing("bili:pushservice")), main.others(later))
    }

    @Test
    fun aRuleThatThrowsOrAPointThatIsGoneIsAFaultButAPointLeftOutOnPurposeIsNot() {
        val here = MethodRef("a.Here", "m")
        val leftOut = MethodRef("a.Elsewhere", "m")
        val feature = Feature("f", "t", category = Category.HOME, defaultOn = true, rules = listOf(Rule.Method(here) { error("boom") }, Rule.Method(leftOut) { error("never") }))
        val router = Router(listOf(feature), Config(listOf(feature)), log)
        fun faults(status: PointStatus) = faultsIn("bili:web", router, listOf(feature), listOf(PointReport(here.id, status, 0)))
        val installed = PointStatus.Installed(Locator.NAME)
        assertEquals(null, faults(installed))
        val gone = PointStatus.NotFound("gone")
        assertEquals(
            ProcessFaults("bili:web", listOf(PointReport(here.id, gone, 0)), listOf(FeatureReport("f", HookStatus.Unhooked(listOf(here.id))))),
            faults(gone),
        )
        var told = 0
        router.onFail = { told++ }
        repeat(2) { router.decide(here, Call(emptyList(), Any::class.java)) }
        assertEquals("told once", 1, told)
        assertEquals(listOf(FeatureReport("f", HookStatus.Failed("IllegalStateException: boom"))), faults(installed)!!.features)
    }
}
