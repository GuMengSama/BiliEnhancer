package io.github.bilienhancer.hook

import android.content.Context
import android.content.ContextWrapper
import io.github.bilienhancer.core.Diagnostics
import io.github.bilienhancer.core.RecordingLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportSenderTest {
    private val log = RecordingLogger()
    private val report = Diagnostics("tv.danmaku.bili", null, null, "defaults", null, emptyList(), emptyList())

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
    fun anUnknownHostVersionIsNull() {
        assertNull(ReportSender(log) { null }.hostVersion())
    }
}
