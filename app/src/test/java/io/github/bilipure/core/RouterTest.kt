package io.github.bilipure.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RouterTest {
    private val log = RecordingLogger()

    private val upper = Feature(
        key = "upper", title = "t", summary = "s", category = Category.AD, defaultOn = false,
        rules = listOf(
            Rule.Moss("pkg.Svc/Rpc") { it + 1 },
            Rule.Rest("/x/y") { (it as String).uppercase() },
            Rule.Kx("a.B") { (it as String) + "!" },
        ),
    )
    private val second = Feature(
        key = "second", title = "t", summary = "s", category = Category.AD, defaultOn = false,
        rules = listOf(Rule.Moss("pkg.Svc/Rpc") { it + 2 }),
    )
    private val boom = Feature(
        key = "boom", title = "t", summary = "s", category = Category.BLOAT, defaultOn = false,
        rules = listOf(Rule.Rest("/boom") { error("kaput") }),
    )
    private val features = Features.all + listOf(upper, second, boom)

    private val config = Config(features)
    private val router = Router(features, config, log)

    private fun enable(vararg keys: String) {
        config.reload(flags(*keys.map { it to true }.toTypedArray()))
    }

    @Test
    fun nothingIsActiveByDefault() {
        AdapterKind.entries.forEach { assertFalse(it.id, router.isActive(it)) }
        assertFalse(router.mossWanted("pkg.Svc/Rpc"))
    }

    @Test
    fun enabledFeatureActivatesOnlyTheKindsItHasRulesFor() {
        enable("second")
        assertTrue(router.isActive(AdapterKind.MOSS))
        assertFalse(router.isActive(AdapterKind.REST))
        assertFalse(router.isActive(AdapterKind.KX))
        enable()
        assertFalse(router.isActive(AdapterKind.MOSS))
    }

    @Test
    fun traceActivatesEveryAdapter() {
        enable(Features.TRACE)
        AdapterKind.entries.forEach { assertTrue(it.id, router.isActive(it)) }
        assertTrue(router.mossWanted("anything"))
    }

    @Test
    fun rulesRunOnlyForEnabledFeaturesAndOnlyOnTheirRoute() {
        val input = byteArrayOf(0)
        assertSame(input, router.applyMoss("pkg.Svc/Rpc", input))
        enable("upper", "second")
        assertArrayEquals(byteArrayOf(0, 1, 2), router.applyMoss("pkg.Svc/Rpc", input))
        assertSame(input, router.applyMoss("pkg.Svc/Other", input))
        assertEquals("ABC", router.applyRest("/x/y", "abc"))
        assertEquals("v!", router.applyKx("a.B", "v"))
        val body = Any()
        assertSame(body, router.applyRest("/not/routed", body))
        assertTrue(router.mossWanted("pkg.Svc/Rpc"))
        assertFalse(router.mossWanted("pkg.Svc/Other"))
    }

    @Test
    fun countsHitsPerFeature() {
        enable("upper", "second")
        repeat(3) { router.applyMoss("pkg.Svc/Rpc", byteArrayOf()) }
        router.applyRest("/x/y", "a")
        val status = router.featureStatuses { AdapterStatus.Installed }.associate { it.key to it.status }
        assertEquals(HookStatus.Active(4), status["upper"])
        assertEquals(HookStatus.Active(3), status["second"])
        assertEquals(HookStatus.Off, status["boom"])
    }

    @Test
    fun throwingRuleMarksFeatureFailedLogsOnceAndPassesTheOriginalOn() {
        enable("boom")
        val body = Any()
        assertSame(body, router.applyRest("/boom", body))
        assertSame(body, router.applyRest("/boom", body))
        assertEquals(1, log.errors.size)
        val status = router.featureStatuses { AdapterStatus.Installed }.first { it.key == "boom" }.status
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
    }

    @Test
    fun failureOfOneFeatureDoesNotStopTheOthersOnTheSameRoute() {
        val bad = Feature("bad", "t", "s", Category.AD, true, listOf(Rule.Moss("r") { error("x") }))
        val good = Feature("good", "t", "s", Category.AD, true, listOf(Rule.Moss("r") { it + 9 }))
        val c = Config(listOf(bad, good))
        val r = Router(listOf(bad, good), c, log)
        assertArrayEquals(byteArrayOf(0, 9), r.applyMoss("r", byteArrayOf(0)))
    }

    @Test
    fun featureNeedingAMissingAdapterReportsMissing() {
        enable("second")
        val status = router.featureStatuses {
            if (it == AdapterKind.MOSS) AdapterStatus.Missing("GrpcEngine") else AdapterStatus.Installed
        }.first { it.key == "second" }.status
        assertEquals(HookStatus.Missing("moss: GrpcEngine"), status)
        val failed = router.featureStatuses { AdapterStatus.Failed("calibration") }.first { it.key == "second" }.status
        assertEquals(HookStatus.Failed("moss: calibration"), failed)
    }

    @Test
    fun traceLogsEachDistinctRouteOnceAndRearmsWhenTurnedBackOn() {
        router.trace(AdapterKind.REST, "/a", "JSON")
        assertTrue(log.infos.isEmpty())

        enable(Features.TRACE)
        router.trace(AdapterKind.REST, "/a", "JSON")
        router.trace(AdapterKind.REST, "/a", "JSON")
        router.trace(AdapterKind.REST, "/b", "JSON")
        router.trace(AdapterKind.MOSS, "pkg.Svc/Rpc", "gRPC", bytes = 12, phase = "req")
        router.trace(AdapterKind.MOSS, "pkg.Svc/Rpc", "gRPC", bytes = 99, phase = "resp")
        router.trace(AdapterKind.MOSS, "pkg.Svc/Rpc", "REST", bytes = 5, phase = "req")
        assertEquals(5, log.infos.size)
        assertEquals("route kind=rest mode=JSON route=/a", log.infos[0])
        assertEquals("route kind=moss mode=gRPC req route=pkg.Svc/Rpc bytes=12", log.infos[2])
        assertEquals(HookStatus.Active(5), router.featureStatuses { AdapterStatus.Installed }.first { it.key == Features.TRACE }.status)

        enable()
        router.trace(AdapterKind.REST, "/c", "JSON")
        assertEquals(5, log.infos.size)

        enable(Features.TRACE)
        router.trace(AdapterKind.REST, "/a", "JSON")
        assertEquals(6, log.infos.size)
    }

    @Test
    fun staysCorrectWhileConfigFlipsUnderConcurrentReaders() {
        val stop = java.util.concurrent.atomic.AtomicBoolean()
        val failures = java.util.concurrent.atomic.AtomicInteger()
        val readers = List(4) {
            Thread {
                while (!stop.get()) {
                    try {
                        val out = router.applyMoss("pkg.Svc/Rpc", byteArrayOf(0))
                        if (out.size !in 1..3 || out[0] != 0.toByte()) failures.incrementAndGet()
                    } catch (t: Throwable) {
                        failures.incrementAndGet()
                    }
                }
            }.also { it.start() }
        }
        repeat(2000) { enable(if (it % 2 == 0) "second" else "upper") }
        stop.set(true)
        readers.forEach { it.join() }
        assertEquals(0, failures.get())
    }
}
