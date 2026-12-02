package io.github.bilipure.hook

import android.content.Context
import android.content.ContextWrapper
import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.RecordingLogger
import org.junit.Assert.assertEquals
import org.junit.Test

/** The provider call itself needs a framework. These cover what must not escape into the host. */
class ReportSenderTest {
    private val log = RecordingLogger()
    private val report = Diagnostics("tv.danmaku.bili", "", "defaults", "", emptyList(), emptyList())

    @Test
    fun aHostWithoutAnApplicationYetIsAWarningNotACrash() {
        ReportSender(log) { null }.send(report)
        assertEquals(1, log.warns.size)
    }

    @Test
    fun aProviderThatCannotBeReachedIsAWarningNotACrash() {
        val app: Context = object : ContextWrapper(null) {
            override fun getContentResolver() = throw SecurityException("not visible")
        }
        ReportSender(log) { app }.send(report)
        assertEquals(1, log.warns.size)
        assertEquals(1, log.throwables.size)
    }

    @Test
    fun anUnknownHostVersionIsEmpty() {
        assertEquals("", ReportSender(log) { null }.hostVersion())
    }
}
