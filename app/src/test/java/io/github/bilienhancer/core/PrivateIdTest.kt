package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateIdTest {
    @Test
    fun aRandomIdIsStrongAndNew() {
        val id = PrivateId.random()
        assertNull(PrivateId.fault(id))
        assertEquals(36, id.length)
        assertNotEquals(id, PrivateId.random())
    }

    @Test
    fun anIdIsFaultyWeakOrStrong() {
        for (id in listOf("", "abc", "abcd efgh", "abcd\u0000efgh", "ab\tcd")) assertNotNull(id, PrivateId.fault(id))
        for (id in listOf("abcd", "a".repeat(29))) {
            assertNull(PrivateId.fault(id))
            assertTrue(PrivateId.isWeak(id))
        }
        assertFalse(PrivateId.isWeak("a".repeat(30)))
    }

    @Test
    fun aTextWithAnIdInItGivesItAway() {
        assertTrue(PrivateId.isIn("我是${PrivateId.random()}"))
        assertFalse(PrivateId.isIn("我是weak-id-1"))
        PrivateId.remember("weak-id-1")
        PrivateId.remember("")
        assertTrue(PrivateId.isIn("我是weak-id-1"))
        assertFalse(PrivateId.isIn("我是小明"))
    }

    /** The expected value comes from Python: `for _ in range(5000): v = hashlib.sha256(v.encode()).hexdigest()`. */
    @Test
    fun thePublicIdIsTheHashOfTheServers() {
        assertEquals("e426180c9f93329d32320b117cd3731ab9d910ded74d5a41719ed6457ece554c", PrivateId.publicId("test-private-user-id-1234567890"))
    }

    @Test
    fun theSettingsStoreOnlyWhatCanBeAnId() {
        val key = sponsorAccountSetting.key
        for (id in listOf("", "abcd")) assertNotNull(id, Write.parse(Features.all, key, id))
        for (id in listOf("abc", "ab cd ef")) assertNull(id, Write.parse(Features.all, key, id))
    }
}
