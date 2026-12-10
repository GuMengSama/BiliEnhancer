package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class AppEntryTest {
    @Test
    fun anEntryIsFoundByTheNameItIsSentAs() {
        for (entry in AppEntry.entries) assertEquals(entry, AppEntry.of(entry.name))
    }

    @Test
    fun theStatusEntryIsSentAsItsName() {
        assertEquals(AppEntry.STATUS, AppEntry.of("STATUS"))
    }

    @Test
    fun aMissingOrUnknownEntryOpensTheHome() {
        assertEquals(AppEntry.HOME, AppEntry.of(null))
        assertEquals(AppEntry.HOME, AppEntry.of(""))
        assertEquals(AppEntry.HOME, AppEntry.of("settings"))
        assertEquals(AppEntry.HOME, AppEntry.of("status"))
    }
}
