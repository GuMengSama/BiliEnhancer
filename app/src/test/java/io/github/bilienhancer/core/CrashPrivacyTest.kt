package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CrashPrivacyTest {
    /** Stands in for Bugly's records: a crash record keeps the user ID in `m` and user data in `S`, a session record in `d` and `r`. */
    class CrashRecord(
        @JvmField var m: String?,
        @JvmField var S: Map<String, String>? = null,
        @JvmField var r: String = "java.lang.NullPointerException",
    )

    class SessionRecord(@JvmField var d: String?, @JvmField var r: Map<String, String>? = null)

    private val userData = mapOf("buildTime" to "b20261201", "buvid" to "XY1A2B3C4D5E6F7A8B9C0D1E2F3A4B5C6D7E8", "extra_live_channel_id" to "7")
    private val userDataWithoutBuvid = userData - BUVID_USER_DATA

    private fun rule(name: String) = crashPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target.className.endsWith(name) }

    @Test
    fun onlyTheBuvidIsStoppedAtTheReporter() {
        val put = rule("CrashReporter")
        fun write(key: String) = put.decide(Call(listOf(null, key, "test"), Void.TYPE))
        assertEquals(Outcome.Return(null), write("buvid"))
        assertEquals(Outcome.Proceed, write("buildTime"))
    }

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
    fun savedCrashRecordsUploadWithoutTheBuvidAndKeepTheOtherUserData() {
        val record = CrashRecord(m = BUGLY_NO_USER, S = userData)

        rule("crash.b").decide(Call(listOf("context", record, "info"), Any::class.java))

        assertEquals(userDataWithoutBuvid, record.S)
        assertEquals(BUGLY_NO_USER, record.m)
        assertEquals("java.lang.NullPointerException", record.r)
    }

    @Test
    fun savedSessionRecordsUploadWithoutTheBuvid() {
        val record = SessionRecord(d = "208259", r = userData)

        rule("proguard.a").decide(Call(listOf(record), Any::class.java))

        assertEquals(userDataWithoutBuvid, record.r)
        assertEquals(BUGLY_NO_USER, record.d)
    }

    @Test
    fun theBuvidLeavesACopySoBuglysOwnUserDataStaysWhole() {
        val record = CrashRecord(m = "208259", S = userData)

        rule("crash.b").decide(Call(listOf("context", record, "info"), Any::class.java))

        assertEquals("XY1A2B3C4D5E6F7A8B9C0D1E2F3A4B5C6D7E8", userData[BUVID_USER_DATA])
    }

    @Test
    fun userDataWithoutTheBuvidIsLeftAlone() {
        val data = mapOf("buildTime" to "b20261201")
        val record = CrashRecord(m = "208259", S = data)

        rule("crash.b").decide(Call(listOf("context", record, "info"), Any::class.java))

        assertSame(data, record.S)
    }

    @Test
    fun theBuvidGoesAfterBrowsingIsBlanked() {
        val record = CrashRecord(m = "208259", S = userData + ("extra_webview_url" to "https://m.bilibili.com/space/208259"))

        crashNavigationPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target == rule("crash.b").target }
            .decide(Call(listOf("context", record, "info"), Any::class.java))
        rule("crash.b").decide(Call(listOf("context", record, "info"), Any::class.java))

        assertEquals(userDataWithoutBuvid + ("extra_webview_url" to ""), record.S)
    }

    @Test
    fun aRecordWithoutTheFieldStillUploads() {
        assertEquals(Outcome.Watched, rule("proguard.a").decide(Call(listOf(Any()), Any::class.java)))
        assertEquals(Outcome.Watched, rule("crash.b").decide(Call(listOf("context", null, "info"), Any::class.java)))
        val noUserData = CrashRecord(m = "208259")
        assertEquals(Outcome.Watched, rule("crash.b").decide(Call(listOf("context", noUserData, "info"), Any::class.java)))
        assertEquals(BUGLY_NO_USER to null, noUserData.m to noUserData.S)
    }
}
