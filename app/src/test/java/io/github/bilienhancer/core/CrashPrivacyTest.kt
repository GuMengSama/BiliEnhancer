package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CrashPrivacyTest {
    /** Stands in for Bugly's records: a crash record keeps the user ID in `m`, a session record in `d`. */
    class CrashRecord(@JvmField var m: String?, @JvmField var r: String = "java.lang.NullPointerException")

    class SessionRecord(@JvmField var d: String?)

    private fun rule(name: String) = crashPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target.className.endsWith(name) }

    private val setUserId = rule("CrashReport")

    private fun setUserId(id: String?): Pair<Outcome, Long> =
        Blocked.tally { setUserId.decide(Call(listOf("context", id), Void.TYPE)) }

    @Test
    fun theMidNeverReachesBugly() {
        assertEquals(Outcome.Rewrite(listOf("context", BUGLY_NO_USER)) to 1L, setUserId("208259"))
    }

    @Test
    fun signOutPutsBackBuglysOwnIdInsteadOfTheEmptyOneItTurnsAway() {
        assertEquals(Outcome.Rewrite(listOf("context", BUGLY_NO_USER)) to 0L, setUserId(""))
        assertEquals(Outcome.Rewrite(listOf("context", BUGLY_NO_USER)) to 0L, setUserId(null))
    }

    @Test
    fun buglysOwnIdPassesUnchanged() {
        assertEquals(Outcome.Proceed to 0L, setUserId(BUGLY_NO_USER))
    }

    @Test
    fun savedCrashRecordsUploadWithoutTheMidAndKeepTheirDiagnostics() {
        val record = CrashRecord(m = "208259")
        val build = rule("crash.b")

        val (outcome, blocked) = Blocked.tally { build.decide(Call(listOf("context", record, "info"), Any::class.java)) }

        assertEquals(Outcome.Watched to 0L, outcome to blocked)
        assertEquals(BUGLY_NO_USER, record.m)
        assertEquals("java.lang.NullPointerException", record.r)
    }

    @Test
    fun savedSessionRecordsUploadWithoutTheMid() {
        val record = SessionRecord(d = "208259")

        assertEquals(Outcome.Watched, rule("proguard.a").decide(Call(listOf(record), Any::class.java)))
        assertEquals(BUGLY_NO_USER, record.d)
    }

    @Test
    fun aRecordWithoutTheFieldStillUploads() {
        assertEquals(Outcome.Watched, rule("proguard.a").decide(Call(listOf(Any()), Any::class.java)))
        assertEquals(Outcome.Watched, rule("crash.b").decide(Call(listOf("context", null, "info"), Any::class.java)))
    }
}
