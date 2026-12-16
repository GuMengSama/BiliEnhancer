package io.github.bilienhancer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatisticsPrivacyTest {
    private fun rule(name: String) = statisticsPrivacy.rules.filterIsInstance<Rule.Method>().single { it.target.name == name }

    /** Stands in for `InfoEyesEvent`: ctime, task, query string and row name sit in renamed String fields. */
    open class Event(@JvmField var d: String?, @JvmField var e: String?, @JvmField var f: String?, @JvmField var g: String? = "row-1")

    class EventV2(query: String?) : Event("20261216120000", "000377", query)

    /** Stands in for `InfoEyesEventV1`, whose public string is a final field of its own. */
    class EventV1(fields: String?, @JvmField val h: String?) : Event("20261216120000", "000122", fields)

    @Test
    fun publicPrefixLosesMidAndOperatorAndKeepsEverySeparator() {
        assertEquals("|9.23.0|1||login_show|show|||", withoutInfoEyesPublicIds("12345|9.23.0|1|46001|login_show|show|||"))
        assertEquals("|9.23.0|2|", withoutInfoEyesPublicIds("12345|9.23.0|2|460011"))
        assertEquals("|9.23.0|-1||a", withoutInfoEyesPublicIds("|9.23.0|-1|46001|a"))
        assertEquals("|9.23.0|1||a", withoutInfoEyesPublicIds("12345|9.23.0|1||a"))
    }

    @Test
    fun blankPrefixesAndOtherStringsAreLeftAlone() {
        assertNull(withoutInfoEyesPublicIds("|9.23.0|1||a|b"))
        assertNull(withoutInfoEyesPublicIds("20261216120000"))
        assertNull(withoutInfoEyesPublicIds("000225"))
        assertNull(withoutInfoEyesPublicIds("app.active.startup-copy.sys|show|a|b"))
        assertNull(withoutInfoEyesPublicIds("12345|show|1|46001"))
    }

    @Test
    fun legacyPublicStringLosesMidAndOid() {
        assertEquals("mid=&ver=9.23.0&net=1&oid=", withoutInfoEyesLegacyPublicIds("mid=12345&ver=9.23.0&net=1&oid=46001"))
        assertEquals("mid=&ver=9.23.0&net=1&oid=", withoutInfoEyesLegacyPublicIds("mid=&ver=9.23.0&net=1&oid=46001"))
        assertNull(withoutInfoEyesLegacyPublicIds("mid=&ver=9.23.0&net=1&oid="))
        assertNull(withoutInfoEyesLegacyPublicIds("a=1&mid=2"))
    }

    @Test
    fun uploadBlanksEveryQueuedEventInPlaceAndCountsEach() {
        val fresh = EventV2("12345|9.23.0|1|46001|login_show|show")
        val clean = EventV2("|9.23.0|1||rank|click")
        val legacy = EventV1("a|b", "mid=12345&ver=9.23.0&net=1&oid=46001")
        val upload = rule("a")
        assertEquals(listOf("java.util.List"), upload.target.params)

        val (outcome, blocked) = Blocked.tally { upload.decide(Call(listOf(listOf(fresh, clean, null, legacy)), Void.TYPE)) }

        assertEquals(Outcome.Watched, outcome)
        assertEquals(2L, blocked)
        assertEquals("|9.23.0|1||login_show|show", fresh.f)
        assertEquals("|9.23.0|1||rank|click", clean.f)
        assertEquals("mid=&ver=9.23.0&net=1&oid=", legacy.h)
        assertEquals("a|b", legacy.f)
        assertEquals("20261216120000", fresh.d)
        assertEquals("000377", fresh.e)
        assertEquals("row-1", fresh.g)
    }

    @Test
    fun serializingANewEventStoresItBlank() {
        val event = EventV2("12345|9.23.0|1|46001|login_show|show")
        val serialize = rule("c")

        val (outcome, blocked) = Blocked.tally { serialize.decide(Call(emptyList(), String::class.java, receiver = event)) }

        assertEquals(Outcome.Watched, outcome)
        assertEquals(1L, blocked)
        assertEquals("|9.23.0|1||login_show|show", event.f)
        assertEquals(0L, Blocked.tally { serialize.decide(Call(emptyList(), String::class.java, receiver = event)) }.second)
    }

    @Test
    fun foregroundIdsAndPublicIdsAreBlankedTogetherInEitherOrder() {
        val query = "12345|9.23.0|1|46001|app.active.startup-copy.sys|show|android-id|imei|session|oaid"
        val both = "|9.23.0|1||app.active.startup-copy.sys|show|||session|"

        assertEquals(both, withoutForegroundQueryIds(withoutInfoEyesPublicIds(query)!!))
        assertEquals(both, withoutInfoEyesPublicIds(withoutForegroundQueryIds(query)!!))
    }

    @Test
    fun scrubReportsWhetherItChangedAnything() {
        assertTrue(scrubInfoEyesPublicIds(EventV2("1|9.23.0|1|46001")))
        assertFalse(scrubInfoEyesPublicIds(EventV2("|9.23.0|1|")))
        assertFalse(scrubInfoEyesPublicIds(EventV2(null)))
    }
}
