package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class BlockCountsTest {
    @Test
    fun savedCountsAddToWhatWasCountedBeforeTheyWereRead() {
        val counts = BlockCounts()
        counts.add("feed_ad", 3)
        counts.restore(mapOf("feed_ad" to 10L, "reply_ad" to 2L))
        counts.add("reply_ad", 1)
        assertEquals(mapOf("feed_ad" to 13L, "reply_ad" to 3L), counts.snapshot())
    }

    @Test
    fun decodeKeepsWhatEncodeWroteAndSkipsWhatItCannotRead() {
        val counts = mapOf("feed_ad" to 13L, "odd\tkey" to 2L)
        assertEquals(counts, BlockCounts.decode(BlockCounts.encode(counts)))
        assertEquals(mapOf("a" to 1L), BlockCounts.decode("a\t1\nb\tx\nc\t-4\nd\n\ne\t1\t2"))
    }
}
