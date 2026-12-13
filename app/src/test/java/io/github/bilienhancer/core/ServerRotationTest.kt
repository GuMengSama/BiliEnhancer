package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerRotationTest {
    private val servers = listOf("https://a", "https://b", "https://c", "https://d")
    private val backoff = longArrayOf(60_000L, 300_000L, 1_800_000L)

    @Test
    fun startsWithTheFirstServerInListOrder() {
        assertEquals(servers, ServerRotation(servers, backoff).order(0L))
    }

    @Test
    fun aServerThatWorkedWithPreferComesFirstAndTheRestWrapAround() {
        val rotation = ServerRotation(servers, backoff)
        rotation.worked("https://b")
        assertEquals(listOf("https://b", "https://c", "https://d", "https://a"), rotation.order(0L))
        rotation.worked("https://c")
        assertEquals(listOf("https://c", "https://d", "https://a", "https://b"), rotation.order(0L))
    }

    @Test
    fun workedWithoutPreferClearsBackoffWithoutStealingPreference() {
        val rotation = ServerRotation(servers, backoff)
        rotation.failed("https://a", nowMs = 0L)
        rotation.worked("https://b", prefer = false)
        assertEquals(listOf("https://b", "https://c", "https://d", "https://a"), rotation.order(10_000L))
        // Once A's cooldown expires, half-open probes A first again.
        assertEquals(listOf("https://a", "https://b", "https://c", "https://d"), rotation.order(60_000L))
    }

    @Test
    fun failedServerMovesBehindHealthyOnesAndEscalatesBackoffUntilRecovered() {
        val rotation = ServerRotation(servers, backoff)
        rotation.failed("https://a", nowMs = 0L)
        assertEquals(listOf("https://b", "https://c", "https://d", "https://a"), rotation.order(59_999L))
        assertEquals(listOf("https://a", "https://b", "https://c", "https://d"), rotation.order(60_000L))

        // Fails again on half-open probe -> escalates to 300_000ms.
        rotation.failed("https://a", nowMs = 60_000L)
        assertEquals(listOf("https://b", "https://c", "https://d", "https://a"), rotation.order(359_999L))
        assertEquals(listOf("https://a", "https://b", "https://c", "https://d"), rotation.order(360_000L))

        // Recovery resets backoff level back to the first step.
        rotation.worked("https://a")
        rotation.failed("https://a", nowMs = 400_000L)
        assertEquals(listOf("https://b", "https://c", "https://d", "https://a"), rotation.order(459_999L))
        assertEquals(listOf("https://a", "https://b", "https://c", "https://d"), rotation.order(460_000L))
    }

    @Test
    fun whenAllServersAreTrippedTheyAreOrderedByEarliestExpiry() {
        val rotation = ServerRotation(listOf("https://a", "https://b", "https://c"), backoff)
        rotation.failed("https://b", nowMs = 1_000L)
        rotation.failed("https://c", nowMs = 2_000L)
        rotation.failed("https://a", nowMs = 3_000L)
        assertEquals(listOf("https://b", "https://c", "https://a"), rotation.order(4_000L))
    }

    @Test
    fun failingFirstThreeServersExposesFourthOnNextLookup() {
        val rotation = ServerRotation(SponsorBlock.SERVERS, backoff)
        val firstThree = rotation.order(0L).take(3)
        for (server in firstThree) rotation.failed(server, nowMs = 0L)
        val next = rotation.order(1_000L)
        assertEquals(SponsorBlock.SERVERS[3], next.first())
        assertEquals(SponsorBlock.SERVERS.size, next.size)
        assertEquals(SponsorBlock.SERVERS.toSet(), next.toSet())
    }

    @Test
    fun unknownServerAndInvalidArgumentsAreHandled() {
        val rotation = ServerRotation(servers, backoff)
        rotation.worked("https://z")
        rotation.failed("https://z", nowMs = 0L)
        assertEquals(servers, rotation.order(0L))
        assertThrows(IllegalArgumentException::class.java) { ServerRotation(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { ServerRotation(listOf("https://a", "https://a")) }
        assertThrows(IllegalArgumentException::class.java) { ServerRotation(servers, longArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) { ServerRotation(servers, longArrayOf(0L)) }
    }
}
