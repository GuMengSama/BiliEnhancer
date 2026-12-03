package io.github.bilipure.hook

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Debug builds only. Keeps the first [MAX_PER_RPC] raw replies of each RPC in this process as
 * `<cacheDir>/bilipure-dump/<rpc, '/' as '_'>/<run>-<n>.bin`, as fixtures for rule tests and a before for device checks.
 * [run] tells the processes apart, so a restarted host does not write over the last one's replies.
 * [cacheDir] is null while the host has no application yet, and a reply then is not counted.
 */
class ReplyDump(private val run: String = System.currentTimeMillis().toString(), private val cacheDir: () -> File?) : (String, ByteArray) -> Unit {
    private val counts = ConcurrentHashMap<String, AtomicInteger>()

    override fun invoke(rpc: String, reply: ByteArray) {
        val root = cacheDir() ?: return
        val n = counts.computeIfAbsent(rpc) { AtomicInteger() }.incrementAndGet()
        if (n > MAX_PER_RPC) return
        val dir = File(root, "$DIR/${rpc.replace('/', '_')}")
        dir.mkdirs()
        File(dir, "$run-$n.bin").writeBytes(reply)
    }

    companion object {
        const val DIR = "bilipure-dump"
        const val MAX_PER_RPC = 5
    }
}
