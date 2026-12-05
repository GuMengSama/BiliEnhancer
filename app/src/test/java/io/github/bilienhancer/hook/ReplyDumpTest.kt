package io.github.bilienhancer.hook

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReplyDumpTest {
    @get:Rule
    val cache = TemporaryFolder()

    private val rpc = "bilibili.app.dynamic.v2.Dynamic/DynAll"

    private fun files(dir: String) = File(cache.root, "bilienhancer-dump/$dir").list().orEmpty().sorted()

    @Test
    fun writesAReplyUnderTheRpcWithItsSlashAsAnUnderscore() {
        val dump = ReplyDump("r") { cache.root }
        dump(rpc, byteArrayOf(1, 2, 3))
        dump(rpc, byteArrayOf(4))
        assertEquals(listOf("r-1.bin", "r-2.bin"), files("bilibili.app.dynamic.v2.Dynamic_DynAll"))
        assertArrayEquals(byteArrayOf(1, 2, 3), File(cache.root, "bilienhancer-dump/bilibili.app.dynamic.v2.Dynamic_DynAll/r-1.bin").readBytes())
        assertArrayEquals(byteArrayOf(4), File(cache.root, "bilienhancer-dump/bilibili.app.dynamic.v2.Dynamic_DynAll/r-2.bin").readBytes())
    }

    @Test
    fun keepsTheFirstFiveRepliesOfAnRpcAndCountsEachRpcOnItsOwn() {
        val dump = ReplyDump("r") { cache.root }
        repeat(8) { dump(rpc, byteArrayOf(it.toByte())) }
        repeat(2) { dump("bilibili.app.show.v1.Popular/Index", byteArrayOf(9)) }
        assertEquals(listOf("r-1.bin", "r-2.bin", "r-3.bin", "r-4.bin", "r-5.bin"), files("bilibili.app.dynamic.v2.Dynamic_DynAll"))
        assertArrayEquals(byteArrayOf(4), File(cache.root, "bilienhancer-dump/bilibili.app.dynamic.v2.Dynamic_DynAll/r-5.bin").readBytes())
        assertEquals(listOf("r-1.bin", "r-2.bin"), files("bilibili.app.show.v1.Popular_Index"))
    }

    @Test
    fun aReplyBeforeTheHostHasAnApplicationIsLostAndDoesNotUseUpTheCount() {
        var dir: File? = null
        val dump = ReplyDump("r") { dir }
        repeat(3) { dump(rpc, byteArrayOf(0)) }
        dir = cache.root
        repeat(6) { dump(rpc, byteArrayOf(1)) }
        assertEquals(listOf("r-1.bin", "r-2.bin", "r-3.bin", "r-4.bin", "r-5.bin"), files("bilibili.app.dynamic.v2.Dynamic_DynAll"))
    }
}
