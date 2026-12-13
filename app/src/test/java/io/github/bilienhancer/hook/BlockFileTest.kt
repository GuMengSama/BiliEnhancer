package io.github.bilienhancer.hook

import io.github.bilienhancer.core.BlockCounts
import io.github.bilienhancer.core.RecordingLogger
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

class BlockFileTest {
    private val dir: File = Files.createTempDirectory("blocked").toFile()
    private val log = RecordingLogger()

    /** Runs scheduled work at once, as a worker that has caught up would. */
    private fun file(process: String, counts: BlockCounts) = BlockFile(dir, process, counts, log) { _, task -> task.run() }

    @Test
    fun countsSurviveARestartAndEachProcessReadsTheOthersFiles() {
        val first = BlockCounts()
        file("main", first).start()
        first.add("feed_ad", 4)

        val restarted = BlockCounts()
        restarted.add("feed_ad", 1)
        val main = file("main", restarted).also { it.start() }
        assertEquals(5L, restarted["feed_ad"])

        val web = BlockCounts()
        file("main:web", web).start()
        web.add("reward_ad", 2)
        assertEquals(mapOf("reward_ad" to 2L), main.others())
        assertEquals(mapOf("feed_ad" to 5L), BlockCounts.decode(File(dir, "blocked-main").readText()))
    }
}
