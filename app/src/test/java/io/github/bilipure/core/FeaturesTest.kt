package io.github.bilipure.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturesTest {
    @Test
    fun keysAreUnique() {
        val keys = Features.all.map { it.key }
        assertEquals(keys.toSet().size, keys.size)
    }

    @Test
    fun everyFeatureHasKeyTitleAndSummary() {
        for (f in Features.all) {
            assertTrue(f.key, f.key.isNotBlank())
            assertTrue(f.key, f.title.isNotBlank())
            assertTrue(f.key, f.summary.isNotBlank())
        }
    }

    @Test
    fun traceIsDeclaredAndOffByDefault() {
        val trace = Features.byKey(Features.TRACE)
        assertNotNull(trace)
        assertFalse(trace!!.defaultOn)
        assertEquals(Category.MISC, trace.category)
    }
}
