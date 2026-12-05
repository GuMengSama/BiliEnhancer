package io.github.bilienhancer.hook

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Rule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class RestAdapterTest {
    private val rig = AdapterRig(
        listOf(
            AdapterRig.feature("list", Rule.Rest("/x/v2/splash/list") { (it as String).uppercase() }),
            AdapterRig.feature("boom", Rule.Rest("/boom") { error("kaput") }),
        ),
    )
    private val adapter = RestAdapter(rig.xposed, rig.router, rig.log)
    private val success = Response::class.java.getMethod("success", Any::class.java, okhttp3.Response::class.java)

    private fun call(path: String, body: Any?) =
        rig.xposed.call(success, null, body, okhttp3.Response(path)) as Response

    @Test
    fun hooksTheTwoParameterSuccessOnly() {
        adapter.scan(testLoader)
        assertEquals(PointStatus.Installed(Locator.NAME), adapter.status)
        assertEquals(success, rig.xposed.hooks.single().target)
    }

    @Test
    fun inactiveLeavesTheBodyAloneButCountsTheCall() {
        adapter.scan(testLoader)
        val body = "abc"
        assertSame(body, call("/x/v2/splash/list", body).body)
        assertEquals(1, adapter.calls)
    }

    @Test
    fun replacesTheBodyOfARoutedPathKeepingTheRawResponse() {
        adapter.scan(testLoader)
        rig.enable("list")
        val response = call("/x/v2/splash/list", "abc")
        assertEquals("ABC", response.body)
        assertEquals("/x/v2/splash/list", response.raw.request().url().encodedPath())
        assertEquals("abc", call("/other", "abc").body)
    }

    @Test
    fun nullBodyAndThrowingRuleBothPassThrough() {
        adapter.scan(testLoader)
        rig.enable("list", "boom")
        assertNull(call("/x/v2/splash/list", null).body)
        assertEquals("keep", call("/boom", "keep").body)
        assertEquals(1, rig.log.errors.size)
    }

    @Test
    fun traceLogsEachPathOnce() {
        adapter.scan(testLoader)
        rig.enable(Features.TRACE)
        call("/a", "x")
        call("/a", "x")
        call("/b", "x")
        assertEquals(
            listOf("route kind=rest mode=JSON route=/a", "route kind=rest mode=JSON route=/b"),
            rig.routeLog,
        )
        assertTrue(rig.router.isActive(AdapterKind.REST))
    }

    @Test
    fun missingRetrofitIsNotFound() {
        adapter.scan(HidingLoader(setOf("retrofit2.Response")))
        assertEquals(PointStatus.NotFound("class retrofit2.Response"), adapter.status)
    }
}
