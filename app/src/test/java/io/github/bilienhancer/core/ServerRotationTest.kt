package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerRotationTest {
    private val servers = listOf("https://a", "https://b", "https://c")

    @Test
    fun startsWithTheFirstServerInListOrder() {
        assertEquals(servers, ServerRotation(servers).order())
    }

    @Test
    fun aServerThatWorkedComesFirstAndTheRestWrapAround() {
        val rotation = ServerRotation(servers)
        rotation.worked("https://b")
        assertEquals(listOf("https://b", "https://c", "https://a"), rotation.order())
        rotation.worked("https://c")
        assertEquals(listOf("https://c", "https://a", "https://b"), rotation.order())
    }

    @Test
    fun theFirstServerCanBePreferredAgain() {
        val rotation = ServerRotation(servers)
        rotation.worked("https://c")
        rotation.worked("https://a")
        assertEquals(servers, rotation.order())
    }

    @Test
    fun aServerOutsideTheListChangesNothing() {
        val rotation = ServerRotation(servers)
        rotation.worked("https://b")
        rotation.worked("https://z")
        assertEquals(listOf("https://b", "https://c", "https://a"), rotation.order())
    }

    @Test
    fun everyOrderHoldsEachServerOnce() {
        val rotation = ServerRotation(SponsorBlock.SERVERS)
        for (server in SponsorBlock.SERVERS) {
            rotation.worked(server)
            assertEquals(server, rotation.order().first())
            assertEquals(SponsorBlock.SERVERS.toSet(), rotation.order().toSet())
            assertEquals(SponsorBlock.SERVERS.size, rotation.order().size)
        }
    }

    @Test
    fun noServersOrDuplicatesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { ServerRotation(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { ServerRotation(listOf("https://a", "https://a")) }
    }
}
