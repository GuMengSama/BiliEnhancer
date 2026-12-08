package io.github.bilienhancer.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconCacheTest {
    private fun cache(maxBytes: Int) = IconCache<String>(maxBytes) { it.length }

    @Test
    fun theCacheHoldsAtMostItsByteBudgetAndDropsTheLeastRecentlyUsedFirst() {
        val cache = cache(10)
        assertTrue(cache.putIfCurrent("a", cache.generation("a"), "1234"))
        assertTrue(cache.putIfCurrent("b", cache.generation("b"), "1234"))
        assertEquals("1234", cache.get("a"))
        assertTrue(cache.putIfCurrent("c", cache.generation("c"), "1234"))
        assertEquals("b was the least recently used", null, cache.get("b"))
        assertEquals("1234", cache.get("a"))
        assertEquals("1234", cache.get("c"))
    }

    @Test
    fun oneBigEntryIsNotKeptAndTwoEntriesOfTheSameKeyCountOnce() {
        val cache = cache(10)
        assertTrue(cache.putIfCurrent("big", 0, "12345678901"))
        assertNull(cache.get("big"))
        cache.putIfCurrent("a", 0, "123456")
        cache.putIfCurrent("a", 0, "123456")
        cache.putIfCurrent("b", 0, "1234")
        assertEquals("123456", cache.get("a"))
        assertEquals("1234", cache.get("b"))
    }

    @Test
    fun aLoadThatStartedBeforeANewIconWasStoredCannotCacheTheOldPicture() {
        val cache = cache(100)
        val seen = cache.generation("k")
        cache.invalidate("k")
        assertFalse("the picture decoded from the old file is stale", cache.putIfCurrent("k", seen, "old"))
        assertNull(cache.get("k"))
        assertTrue(cache.putIfCurrent("k", cache.generation("k"), "new"))
        assertEquals("new", cache.get("k"))
    }

    @Test
    fun aLoadThatReadTheOldFileWhileTheStoreWasWritingStillLosesToTheInvalidateAfterTheWrite() {
        val cache = cache(100)
        val seen = cache.generation("k")
        cache.putIfCurrent("other", cache.generation("other"), "x")
        cache.invalidate("k")
        assertFalse(cache.putIfCurrent("k", seen, "old"))
        assertEquals("x", cache.get("other"))
    }

    @Test
    fun invalidatingAKeyDropsItsEntryAndFreesItsBytes() {
        val cache = cache(8)
        cache.putIfCurrent("a", 0, "12345678")
        cache.invalidate("a")
        assertNull(cache.get("a"))
        assertTrue(cache.putIfCurrent("b", 0, "12345678"))
        assertEquals("12345678", cache.get("b"))
    }
}
