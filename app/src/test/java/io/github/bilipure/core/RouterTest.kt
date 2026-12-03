package io.github.bilipure.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private val teenRef = MethodRef("com.example.Teen", "show", listOf("android.app.Activity"))
private val keyRef = MethodRef("com.example.Dialogs", "add", listOf("com.example.Info", "int"))
private val plainRef = MethodRef("c.D", "m")
private val stringRef = MethodRef("c.D", "m", listOf("java.lang.String"))
private val installed = installedPoints(teenRef, keyRef, plainRef, stringRef)
private val needRef = MethodRef("c.D", "need")
private val alsoNeedRef = MethodRef("c.D", "alsoNeed")
private val extraRef = MethodRef("c.D", "extra")
private val spareRef = MethodRef("c.D", "spare")

class RouterTest {
    private val log = RecordingLogger()

    private val upper = Feature(
        key = "upper", title = "t", summary = "s", category = Category.AD, defaultOn = false,
        rules = listOf(
            Rule.Moss("pkg.Svc/Rpc") { it + 1 },
            Rule.Rest("/x/y") { (it as String).uppercase() },
            Rule.Kx("a.B") { it.put("seen", "upper") },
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
    private val teen = Feature(
        key = "teen", title = "t", summary = "s", category = Category.POPUP, defaultOn = false,
        rules = listOf(Rule.Method(teenRef) { Outcome.Return("teen") }),
    )
    private val features = listOfNotNull(Features.byKey(Features.TRACE)) + listOf(upper, second, boom, teen)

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
        assertFalse(router.isActive(AdapterKind.METHOD))
        enable("teen")
        assertTrue(router.isActive(AdapterKind.METHOD))
        enable()
        assertFalse(router.isActive(AdapterKind.MOSS))
        assertFalse(router.isActive(AdapterKind.METHOD))
    }

    @Test
    fun traceActivatesTheResponseAdapters() {
        enable(Features.TRACE)
        listOf(AdapterKind.MOSS, AdapterKind.REST, AdapterKind.KX).forEach { assertTrue(it.id, router.isActive(it)) }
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
        assertEquals("""{"seen":"upper"}""", router.applyKx("a.B", "{}", null))
        val body = Any()
        assertSame(body, router.applyRest("/not/routed", body))
        assertTrue(router.mossWanted("pkg.Svc/Rpc"))
        assertFalse(router.mossWanted("pkg.Svc/Other"))
    }

    private fun call(vararg args: Any?) = Call(args.toList(), Any::class.java)

    private fun kxRouter(vararg rules: Rule.Kx, enabled: Boolean = true): Router {
        val feature = Feature("kx", "t", "s", Category.AD, enabled, rules.toList())
        return Router(listOf(feature), Config(listOf(feature)), log)
    }

    private fun parse(text: String) = JSONObject(text)

    @Test
    fun kxEditsTheRootObjectOfTheTextAndKeepsTheRest() {
        val r = kxRouter(Rule.Kx("t.Root") { it.put("list", org.json.JSONArray()) })
        val out = parse(r.applyKx("t.Root", """{"list":[1,2],"keep":"me"}""", null))
        assertEquals(0, out.getJSONArray("list").length())
        assertEquals("me", out.getString("keep"))
    }

    @Test
    fun kxWithAFieldEditsOnlyThatObjectInsideTheEnvelope() {
        val r = kxRouter(Rule.Kx("t.Data") { it.put("show", org.json.JSONArray()) })
        val out = parse(r.applyKx("t.Data", """{"code":0,"show":[1],"data":{"show":[1],"id":7}}""", "data"))
        assertEquals(1, out.getJSONArray("show").length())
        assertEquals(0, out.getJSONObject("data").getJSONArray("show").length())
        assertEquals(7, out.getJSONObject("data").getInt("id"))
    }

    @Test
    fun kxTextThatIsNotAnObjectOrWithoutTheFieldObjectComesBackAsItWas() {
        val r = kxRouter(Rule.Kx("t.Data") { it.put("x", 1) })
        for ((text, field) in listOf("[1]" to null, "nope" to null, "" to null, """{"data":null}""" to "data", """{"data":[1]}""" to "data", "{}" to "data")) {
            assertSame(text, r.applyKx("t.Data", text, field))
        }
        assertEquals(HookStatus.Active(0), r.featureStatuses(installed).single().status)
    }

    @Test
    fun kxWantedFollowsTheConfig() {
        val r = kxRouter(Rule.Kx("t.Root") { }, enabled = false)
        assertFalse(r.kxWanted("t.Root"))
        val on = kxRouter(Rule.Kx("t.Root") { })
        assertTrue(on.kxWanted("t.Root"))
        assertFalse(on.kxWanted("t.Other"))
    }

    @Test
    fun kxRuleOfADisabledFeatureLeavesTheTextAlone() {
        val r = kxRouter(Rule.Kx("t.Root") { it.put("x", 1) }, enabled = false)
        assertSame("{}", r.applyKx("t.Root", "{}", null))
    }

    @Test
    fun kxRulesOfSeveralFeaturesAllEditTheSameParse() {
        val a = Feature("a", "t", "s", Category.AD, true, listOf(Rule.Kx("t.Root") { it.put("a", 1) }))
        val b = Feature("b", "t", "s", Category.AD, true, listOf(Rule.Kx("t.Root") { it.put("b", 2) }))
        val r = Router(listOf(a, b), Config(listOf(a, b)), log)
        val out = parse(r.applyKx("t.Root", "{}", null))
        assertEquals(1, out.getInt("a"))
        assertEquals(2, out.getInt("b"))
    }

    @Test
    fun throwingKxRuleFailsItsFeatureAndTheTextPassesOnUnedited() {
        val bad = Feature("bad", "t", "s", Category.AD, true, listOf(Rule.Kx("t.Root") { it.put("half", 1); error("kaput") }))
        val good = Feature("good", "t", "s", Category.AD, true, listOf(Rule.Kx("t.Root") { it.put("good", 1) }))
        val r = Router(listOf(bad, good), Config(listOf(bad, good)), log)
        assertSame("{}", r.applyKx("t.Root", "{}", null))
        assertEquals(1, log.errors.size)
        assertEquals(listOf("good"), parse(r.applyKx("t.Root", "{}", null)).keys().asSequence().toList())
        val status = r.featureStatuses(installed).first { it.key == "bad" }.status
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
    }

    private fun method(ref: MethodRef, optional: Boolean = false) = Rule.Method(ref, optional) { Outcome.Proceed }

    private fun statusOf(rules: List<Rule>, points: Map<String, PointStatus>, enabled: Boolean = true): HookStatus {
        val feature = Feature("f", "t", "s", Category.AD, true, rules)
        val own = Config(listOf(feature)).also { it.reload(flags("f" to enabled)) }
        return Router(listOf(feature), own, log).featureStatuses(points).single().status
    }

    private val withOptional = listOf(method(needRef), method(alsoNeedRef), method(extraRef, optional = true))

    @Test
    fun aFeatureIsActiveWhenOnlyOptionalPointsAreMissing() {
        assertEquals(HookStatus.Active(0), statusOf(withOptional, installedPoints(needRef, alsoNeedRef)))
    }

    @Test
    fun aMissingRequiredPointUnhooksTheFeatureAndOptionalOnesAreNotNamed() {
        assertEquals(HookStatus.Unhooked(listOf(alsoNeedRef.id)), statusOf(withOptional, installedPoints(needRef)))
    }

    @Test
    fun aFeatureWithNoPointInstalledIsUnhookedAndNamesEveryPointOptionalOnesToo() {
        assertEquals(
            HookStatus.Unhooked(listOf(needRef.id, alsoNeedRef.id, extraRef.id)),
            statusOf(withOptional, installedPoints()),
        )
    }

    @Test
    fun aSwitchedOffFeatureIsOffWhateverPointsAreMissing() {
        assertEquals(HookStatus.Off, statusOf(withOptional, installedPoints(), enabled = false))
    }

    @Test
    fun aFeatureOfOptionalRulesOnlyNeedsOnePointInstalled() {
        val optionalOnly = listOf(method(extraRef, optional = true), method(spareRef, optional = true))
        assertEquals(HookStatus.Active(0), statusOf(optionalOnly, installedPoints(spareRef)))
        assertEquals(HookStatus.Unhooked(listOf(extraRef.id, spareRef.id)), statusOf(optionalOnly, installedPoints()))
    }

    @Test
    fun aPointOneRuleNeedsStaysRequiredWhenAnotherRuleOfTheFeatureMarksItOptional() {
        val shared = listOf(method(needRef), method(needRef, optional = true), method(alsoNeedRef))
        assertEquals(HookStatus.Unhooked(listOf(needRef.id)), statusOf(shared, installedPoints(alsoNeedRef)))
    }

    @Test
    fun methodTargetsListEveryRuleWhetherEnabledOrNot() {
        assertEquals(setOf(teenRef), router.methodTargets)
    }

    @Test
    fun decideAnswersForAnEnabledFeatureAndProceedsOtherwise() {
        assertEquals(Outcome.Proceed, router.decide(teenRef, call()))
        enable("teen")
        assertEquals(Outcome.Return("teen"), router.decide(teenRef, call()))
        assertEquals(Outcome.Proceed, router.decide(keyRef, call()))
        enable()
        assertEquals(Outcome.Proceed, router.decide(teenRef, call()))
    }

    @Test
    fun decideLetsTheFirstAnsweringFeatureWinAndSkipsThoseThatProceed() {
        val ref = MethodRef("c.D", "m")
        val pass = Feature("pass", "t", "s", Category.POPUP, true, listOf(Rule.Method(ref) { Outcome.Proceed }))
        val first = Feature("first", "t", "s", Category.POPUP, true, listOf(Rule.Method(ref) { Outcome.Return(1) }))
        val last = Feature("last", "t", "s", Category.POPUP, true, listOf(Rule.Method(ref) { Outcome.Return(2) }))
        val r = Router(listOf(pass, first, last), Config(listOf(pass, first, last)), log)
        assertEquals(Outcome.Return(1), r.decide(ref, call()))
        val hits = r.featureStatuses(installed).associate { it.key to it.status }
        assertEquals(HookStatus.Active(0), hits["pass"])
        assertEquals(HookStatus.Active(1), hits["first"])
        assertEquals(HookStatus.Active(0), hits["last"])
    }

    @Test
    fun decideHandsTheRuleTheCallArguments() {
        val ref = MethodRef("c.D", "m", listOf("java.lang.String"))
        val echo = Feature("echo", "t", "s", Category.POPUP, true, listOf(Rule.Method(ref) { c ->
            if (c.args[0] == "block") Outcome.Return(c.returnType.name) else Outcome.Proceed
        }))
        val r = Router(listOf(echo), Config(listOf(echo)), log)
        assertEquals(Outcome.Proceed, r.decide(ref, Call(listOf("other"), String::class.java)))
        assertEquals(Outcome.Return("java.lang.String"), r.decide(ref, Call(listOf("block"), String::class.java)))
    }

    @Test
    fun throwingMethodRuleFailsTheFeatureAndTheCallProceeds() {
        val ref = MethodRef("c.D", "m")
        val bad = Feature("bad", "t", "s", Category.POPUP, true, listOf(Rule.Method(ref) { error("kaput") }))
        val good = Feature("good", "t", "s", Category.POPUP, true, listOf(Rule.Method(ref) { Outcome.Return(7) }))
        val r = Router(listOf(bad, good), Config(listOf(bad, good)), log)
        assertEquals(Outcome.Return(7), r.decide(ref, call()))
        assertEquals(Outcome.Return(7), r.decide(ref, call()))
        assertEquals(1, log.errors.size)
        val status = r.featureStatuses(installed).first { it.key == "bad" }.status
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
        assertEquals(Outcome.Proceed, Router(listOf(bad), Config(listOf(bad)), log).decide(ref, call()))
    }

    @Test
    fun anAnswerTheMethodCannotReturnFailsTheFeatureAndTheCallProceeds() {
        val ref = MethodRef("c.D", "m")
        fun answering(value: Any?) = Feature("f", "t", "s", Category.POPUP, true, listOf(Rule.Method(ref) { Outcome.Return(value) }))
        fun decide(value: Any?, type: Class<*>): Outcome {
            val f = answering(value)
            return Router(listOf(f), Config(listOf(f)), log).decide(ref, Call(emptyList(), type))
        }
        assertEquals(Outcome.Return(false), decide(false, Boolean::class.javaPrimitiveType!!))
        assertEquals(Outcome.Return(null), decide(null, Void.TYPE))
        assertEquals(Outcome.Return(null), decide(null, String::class.java))
        assertEquals(Outcome.Return(arrayListOf<Any>()), decide(arrayListOf<Any>(), List::class.java))
        assertEquals(Outcome.Proceed, decide(null, Boolean::class.javaPrimitiveType!!))
        assertEquals(Outcome.Proceed, decide("x", Boolean::class.javaPrimitiveType!!))
        assertEquals(Outcome.Proceed, decide(1, Void.TYPE))
        assertEquals(Outcome.Proceed, decide(1, String::class.java))
        assertEquals(4, log.errors.size)
    }

    @Test
    fun firstHitOfAFeatureLogsOnceWithItsRoute() {
        enable("upper", "teen")
        router.applyRest("/x/y", "a")
        router.applyRest("/x/y", "a")
        router.applyMoss("pkg.Svc/Rpc", byteArrayOf())
        router.decide(teenRef, call())
        router.decide(teenRef, call())
        assertEquals(
            listOf(
                "hit feature=upper route=/x/y",
                "hit feature=teen route=com.example.Teen.show",
            ),
            log.infos,
        )
    }

    @Test
    fun countsHitsPerFeature() {
        enable("upper", "second")
        repeat(3) { router.applyMoss("pkg.Svc/Rpc", byteArrayOf()) }
        router.applyRest("/x/y", "a")
        val status = router.featureStatuses(installed).associate { it.key to it.status }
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
        val status = router.featureStatuses(installed).first { it.key == "boom" }.status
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
        assertEquals(HookStatus.Active(5), router.featureStatuses(installed).first { it.key == Features.TRACE }.status)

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
