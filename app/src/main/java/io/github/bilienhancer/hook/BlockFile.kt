package io.github.bilienhancer.hook

import io.github.bilienhancer.core.BlockCounts
import io.github.bilienhancer.core.Logger
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps [counts] across restarts in the host's data dir. Each process writes only its own file, so the main and web
 * processes never write the same one; [others] reads what the other processes saved. [saved] runs after each save.
 */
class BlockFile(
    private val dir: File,
    process: String,
    private val counts: BlockCounts,
    private val log: Logger,
    private val saved: () -> Unit = {},
    private val schedule: (delayMs: Long, Runnable) -> Unit,
) {
    private val own = File(dir, "$PREFIX$process")
    private val pending = AtomicBoolean()

    /** Reads the saved counts off the calling thread, then saves a while after each change. Unreadable, it never saves. */
    fun start() {
        schedule(0) {
            val before = try {
                read(own)
            } catch (t: Throwable) {
                log.warn("counts: cannot read $own, not saving this run", t)
                return@schedule
            }
            counts.restore(before)
            counts.onAdd = ::changed
            changed()
        }
    }

    /** The counts the other processes saved, added up. */
    fun others(): Map<String, Long> {
        val files = dir.listFiles { file -> file.name.startsWith(PREFIX) && file.name != own.name }.orEmpty()
        val sum = HashMap<String, Long>()
        for (file in files) {
            try {
                read(file).forEach { (key, count) -> sum.merge(key, count, Long::plus) }
            } catch (t: Throwable) {
                log.warn("counts: cannot read $file", t)
            }
        }
        return sum
    }

    private fun changed() {
        if (pending.compareAndSet(false, true)) schedule(SAVE_DELAY_MS) {
            pending.set(false)
            save()
        }
    }

    private fun save() {
        try {
            dir.mkdirs()
            val tmp = File(dir, "${own.name}.tmp")
            tmp.writeText(BlockCounts.encode(counts.snapshot()))
            check(tmp.renameTo(own)) { "cannot replace $own" }
            saved()
        } catch (t: Throwable) {
            log.warn("counts: not saved", t)
        }
    }

    private fun read(file: File): Map<String, Long> = if (file.isFile) BlockCounts.decode(file.readText()) else emptyMap()

    companion object {
        /** Under the host's data dir, beside its own files. */
        const val DIR = "files/bilienhancer"
        private const val PREFIX = "blocked-"

        /** A count lost to a killed process is at most this old. */
        private const val SAVE_DELAY_MS = 10_000L
    }
}
