package io.github.bilienhancer.hook

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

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
        const val DIR = "bilienhancer-dump"
        const val MAX_PER_RPC = 5
    }
}
