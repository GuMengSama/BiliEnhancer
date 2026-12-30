package io.github.bilienhancer.core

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
private val oldRef = MethodRef("c.D", "old")
private val movedRef = MethodRef("c.D", "moved")
private val baseRef = MethodRef("c.D", "base")
private val ctorRef = MethodRef("c.D", "<init>", listOf("java.util.List", "int"))

// Adjacent, so the since and until edges are all that tell the two versions apart.
private const val V2 = 200L
private const val V1 = V2 - 1

class RouterTest {
    private val log = RecordingLogger()

    private val upper = Feature(
        key = "upper", title = "t", summary = "s", category = Category.HOME, defaultOn = false,
        rules = listOf(
            Rule.Moss("pkg.Svc/Rpc") { it + 1 },
            Rule.Rest("/x/y") { (it as String).uppercase() },
            Rule.Kx("a.B") { it.put("seen", "upper") },
        ),
    )
    private val second = Feature(
        key = "second", title = "t", summary = "s", category = Category.HOME, defaultOn = false,
        rules = listOf(Rule.Moss("pkg.Svc/Rpc") { it + 2 }),
    )
    private val teen = Feature(
        key = "teen", title = "t", summary = "s", category = Category.STARTUP, defaultOn = false,
        rules = listOf(Rule.Method(teenRef) { Outcome.Return("teen") }),
    )
    private val features = listOfNotNull(Features.byKey(Features.TRACE)) + listOf(upper, second, teen)

    private val config = Config(features)
    private val router = Router(features, config, log)

    private fun enable(vararg keys: String) {
        config.reload(flags(*keys.map { it to true }.toTypedArray()))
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
    fun onlyEnabledFeaturesAndTraceWantTheirPoints() {
        assertEquals(emptySet<String>(), router.wantedPoints())
        enable("second", "teen")
        assertEquals(setOf(AdapterKind.MOSS.id, teenRef.id), router.wantedPoints())
        enable(Features.TRACE)
        assertEquals(setOf(AdapterKind.MOSS.id, AdapterKind.REST.id, AdapterKind.KX.id), router.wantedPoints())
    }

    @Test
    fun traceIsBrokenOnlyWhenNoRouteAdapterIsInstalled() {
        enable(Features.TRACE)
        fun status(points: Map<String, PointStatus>) = router.featureStatuses(points).first { it.key == Features.TRACE }.status
        assertEquals(HookStatus.Active(0), status(mapOf(AdapterKind.REST.id to PointStatus.Installed(Locator.NAME))))
        val gone = listOf(AdapterKind.MOSS.id, AdapterKind.REST.id, AdapterKind.KX.id)
        assertEquals(HookStatus.Unhooked(gone), status(gone.associateWith { PointStatus.NotFound("gone") }))
    }

    @Test
    fun aLocatedMethodReachesEveryRuleAndOneThatCannotUseItFailsAlone() {
        val located = String::class.java.getMethod("trim")
        val got = ArrayList<java.lang.reflect.Method>()
        fun feature(key: String, ref: MethodRef, found: (java.lang.reflect.Method) -> Unit) =
            Feature(key, "t", "s", Category.HOME, true, listOf(Rule.Method(ref, found = found) { Outcome.Proceed }))
        val features = listOf(feature("bad", teenRef) { error("unusable") }, feature("good", teenRef) { got.add(it) }, feature("other", extraRef) { got.add(it) })
        val router = Router(features, Config(features), log)
        router.found(teenRef, located)
        assertEquals(listOf(located), got)
        assertEquals(listOf(false, true, true), features.map { router.live(it.key) })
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

    private fun ctorCall(vararg args: Any?) =
        Call(args.toList(), Void.TYPE, listOf(List::class.java, Int::class.javaPrimitiveType!!))

    private fun methodRouter(ref: MethodRef, decide: (Call) -> Outcome): Router {
        val feature = Feature("f", "t", "s", Category.HOME, true, listOf(Rule.Method(ref, decide = decide)))
        return Router(listOf(feature), Config(listOf(feature)), log)
    }

    private fun kxRouter(vararg rules: Rule.Kx, enabled: Boolean = true, host: Long? = null): Router {
        val feature = Feature("kx", "t", "s", Category.HOME, enabled, rules.toList())
        return Router(listOf(feature), Config(listOf(feature)), log, host)
    }

    private fun parse(text: String) = JSONObject(text)

    @Test
    fun kxTextThatIsNotAnObjectOrWithoutTheFieldObjectComesBackAsItWas() {
        val r = kxRouter(Rule.Kx("t.Data") { it.put("x", 1) })
        for ((text, field) in listOf("[1]" to null, "nope" to null, "" to null, """{"data":null}""" to "data", """{"data":[1]}""" to "data", "{}" to "data")) {
            assertSame(text, r.applyKx("t.Data", text, field))
        }
        assertEquals(HookStatus.Active(0), r.featureStatuses(installed).single().status)
    }

    @Test
    fun throwingKxRuleFailsItsFeatureAndTheTextPassesOnUnedited() {
        val bad = Feature("bad", "t", "s", Category.HOME, true, listOf(Rule.Kx("t.Root") { it.put("half", 1); error("kaput") }))
        val good = Feature("good", "t", "s", Category.HOME, true, listOf(Rule.Kx("t.Root") { it.put("good", 1) }))
        val r = Router(listOf(bad, good), Config(listOf(bad, good)), log)
        assertSame("{}", r.applyKx("t.Root", "{}", null))
        assertEquals(1, log.errors.size)
        assertEquals(listOf("good"), parse(r.applyKx("t.Root", "{}", null)).keys().asSequence().toList())
        val status = r.featureStatuses(installed).first { it.key == "bad" }.status
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
    }

    private fun method(ref: MethodRef, optional: Boolean = false, versions: Versions = Versions.ALL) =
        Rule.Method(ref, optional, versions) { Outcome.Proceed }

    private fun routerOf(rules: List<Rule>, host: Long? = null, enabled: Boolean = true): Router {
        val feature = Feature("f", "t", "s", Category.HOME, true, rules)
        val own = Config(listOf(feature)).also { it.reload(flags("f" to enabled)) }
        return Router(listOf(feature), own, log, host)
    }

    private fun statusOf(rules: List<Rule>, points: Map<String, PointStatus>, enabled: Boolean = true, host: Long? = null): HookStatus =
        routerOf(rules, host, enabled).featureStatuses(points).single().status

    private val withOptional = listOf(method(needRef), method(alsoNeedRef), method(extraRef, optional = true))

    @Test
    fun optionalPointsAreReportedOnlyWhenNothingInstalled() {
        assertEquals(HookStatus.Active(0), statusOf(withOptional, installedPoints(needRef, alsoNeedRef)))
        assertEquals(HookStatus.Unhooked(listOf(alsoNeedRef.id)), statusOf(withOptional, installedPoints(needRef)))
        assertEquals(HookStatus.Unhooked(listOf(needRef.id, alsoNeedRef.id, extraRef.id)), statusOf(withOptional, installedPoints()))
        assertEquals(HookStatus.Off, statusOf(withOptional, installedPoints(), enabled = false))
    }

    @Test
    fun aPointOneRuleNeedsStaysRequiredWhenAnotherRuleOfTheFeatureMarksItOptional() {
        val shared = listOf(method(needRef), method(needRef, optional = true), method(alsoNeedRef))
        assertEquals(HookStatus.Unhooked(listOf(needRef.id)), statusOf(shared, installedPoints(alsoNeedRef)))
    }

    private val migration = listOf(
        method(oldRef, versions = Versions(until = V2)),
        method(movedRef, versions = Versions(since = V2)),
    )

    @Test
    fun onlyTheTargetForTheRunningVersionAffectsStatus() {
        assertEquals(HookStatus.Active(0), statusOf(migration, installedPoints(oldRef), host = V1))
        assertEquals(HookStatus.Active(0), statusOf(migration, installedPoints(movedRef), host = V2))
        assertEquals(HookStatus.Unhooked(listOf(movedRef.id)), statusOf(migration, installedPoints(), host = V2))
        assertEquals(HookStatus.Unhooked(listOf(oldRef.id)), statusOf(migration, installedPoints(), host = V1))
    }

    @Test
    fun methodTargetsLeaveOutATargetOnlyInapplicableRulesUse() {
        val shared = method(baseRef)
        assertEquals(setOf(oldRef, baseRef), routerOf(migration + shared, host = V1).methodTargets)
        assertEquals(setOf(movedRef, baseRef), routerOf(migration + shared, host = V2).methodTargets)
    }

    @Test
    fun aFeatureWhoseRulesAllLieOutsideTheHostIsNotApplicableWhenOnAndOffWhenOff() {
        val oldOnly = listOf(method(oldRef, versions = Versions(until = V2)))
        assertEquals(HookStatus.NotApplicable, statusOf(oldOnly, installedPoints(), host = V2))
        assertEquals(HookStatus.NotApplicable, statusOf(oldOnly, installedPoints(oldRef), host = V2))
        assertEquals(HookStatus.Off, statusOf(oldOnly, installedPoints(), enabled = false, host = V2))
    }

    @Test
    fun aWatchingRuleDoesNotStopTheRulesAfterIt() {
        val ref = MethodRef("c.D", "m")
        val watch = Feature("watch", "t", "s", Category.HOME, true, listOf(Rule.Method(ref) { Blocked.add(1); Outcome.Watched }))
        val answer = Feature("answer", "t", "s", Category.HOME, true, listOf(Rule.Method(ref) { Blocked.add(1); Outcome.Return(3) }))
        val r = Router(listOf(watch, answer), Config(listOf(watch, answer)), log)
        assertEquals(Outcome.Return(3), r.decide(ref, call()))
        val status = r.featureStatuses(installed).associate { it.key to it.status }
        assertEquals(HookStatus.Active(1), status["watch"])
        assertEquals(HookStatus.Active(1), status["answer"])
    }

    @Test
    fun liveFollowsTheConfigAndFailureAndFailTurnsTheFeatureOffInPlace() {
        enable("teen")
        assertTrue(router.live("teen"))
        assertFalse(router.live("upper"))
        router.fail("teen", IllegalStateException("kaput"))
        router.fail("teen", IllegalStateException("again"))
        assertFalse(router.live("teen"))
        assertEquals(1, log.errors.size)
        assertEquals(Outcome.Proceed, router.decide(teenRef, call()))
        val status = router.featureStatuses(installed).first { it.key == "teen" }.status
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
        enable()
        enable("teen")
        assertFalse(router.live("teen"))
    }

    @Test
    fun throwingMethodRuleFailsTheFeatureAndTheCallProceeds() {
        val ref = MethodRef("c.D", "m")
        val bad = Feature("bad", "t", "s", Category.STARTUP, true, listOf(Rule.Method(ref) { error("kaput") }))
        val good = Feature("good", "t", "s", Category.STARTUP, true, listOf(Rule.Method(ref) { Outcome.Return(7) }))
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
        fun answering(value: Any?) = Feature("f", "t", "s", Category.STARTUP, true, listOf(Rule.Method(ref) { Outcome.Return(value) }))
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
    fun aRewriteWithAnotherArityFailsTheFeatureAndTheCallProceeds() {
        val r = methodRouter(ctorRef) { Outcome.Rewrite(listOf(emptyList<String>())) }
        assertEquals(Outcome.Proceed, r.decide(ctorRef, ctorCall(listOf("a"), 3)))
        assertEquals(Outcome.Proceed, r.decide(ctorRef, ctorCall(listOf("a"), 3)))
        val status = r.featureStatuses(installedPoints(ctorRef)).single().status
        assertTrue(status.toString(), status is HookStatus.Failed && "1 arguments, the method takes 2" in status.error)
        assertEquals(1, log.errors.size)
    }

    @Test
    fun aRewriteOfAnArgumentItsParameterCannotTakeFailsTheFeatureAndTheCallProceeds() {
        fun rewriting(vararg args: Any?): Outcome {
            val r = methodRouter(ctorRef) { Outcome.Rewrite(args.toList()) }
            return r.decide(ctorRef, ctorCall(listOf("a"), 3))
        }
        assertEquals(Outcome.Rewrite(listOf(null, 1)), rewriting(null, 1))
        assertEquals(Outcome.Rewrite(listOf(arrayListOf<Any>(), 1)), rewriting(arrayListOf<Any>(), 1))
        assertEquals(Outcome.Proceed, rewriting("not a list", 1))
        assertEquals(Outcome.Proceed, rewriting(emptyList<String>(), "1"))
        assertEquals(Outcome.Proceed, rewriting(emptyList<String>(), null))
        assertEquals(Outcome.Proceed, rewriting(emptyList<String>(), 1L))
        assertEquals(4, log.errors.size)
    }

    @Test
    fun rewritesChainThroughSubsequentRulesAndShortCircuitOnReturn() {
        val seen = ArrayList<Any?>()
        val first = Feature("first", "t", "s", Category.HOME, true, listOf(Rule.Method(stringRef) {
            seen.add(it.args.single())
            Blocked.add(1)
            Outcome.Rewrite(listOf("${it.args.single()}_1"))
        }))
        val proceed = Feature("proceed", "t", "s", Category.HOME, true, listOf(Rule.Method(stringRef) {
            seen.add(it.args.single())
            Blocked.add(1)
            Outcome.Proceed
        }))
        val second = Feature("second", "t", "s", Category.HOME, true, listOf(Rule.Method(stringRef) {
            seen.add(it.args.single())
            Blocked.add(1)
            Outcome.Rewrite(listOf("${it.args.single()}_2"))
        }))
        val r = Router(listOf(first, proceed, second), Config(listOf(first, proceed, second)), log)
        assertEquals(Outcome.Rewrite(listOf("a_1_2")), r.decide(stringRef, Call(listOf("a"), String::class.java, listOf(String::class.java))))
        assertEquals(listOf<Any?>("a", "a_1", "a_1"), seen)
        val status = r.featureStatuses(installedPoints(stringRef)).associate { it.key to it.status }
        assertEquals(HookStatus.Active(1), status["first"])
        assertEquals(HookStatus.Active(0), status["proceed"])
        assertEquals(HookStatus.Active(1), status["second"])

        val throwing = Feature("boom", "t", "s", Category.HOME, true, listOf(Rule.Method(stringRef) { error("kaput") }))
        val after = Feature("after", "t", "s", Category.HOME, true, listOf(Rule.Method(stringRef) { Outcome.After {} }))
        val rFail = Router(listOf(first, throwing, after), Config(listOf(first, throwing, after)), log)
        assertEquals(Outcome.Rewrite(listOf("a_1")), rFail.decide(stringRef, Call(listOf("a"), String::class.java, listOf(String::class.java))))
        val failStatus = rFail.featureStatuses(installedPoints(stringRef)).associate { it.key to it.status }
        assertEquals(HookStatus.Active(1), failStatus["first"])
        assertTrue(failStatus["boom"].toString(), failStatus["boom"] is HookStatus.Failed)
        assertTrue(failStatus["after"].toString(), failStatus["after"] is HookStatus.Failed)

        val answer = Feature("answer", "t", "s", Category.HOME, true, listOf(Rule.Method(stringRef) { Blocked.add(1); Outcome.Return("${it.args.single()}_ret") }))
        val rReturnAfterRewrite = Router(listOf(first, answer, second), Config(listOf(first, answer, second)), log)
        assertEquals(Outcome.Return("a_1_ret"), rReturnAfterRewrite.decide(stringRef, Call(listOf("a"), String::class.java, listOf(String::class.java))))
        val retStatus = rReturnAfterRewrite.featureStatuses(installedPoints(stringRef)).associate { it.key to it.status }
        assertEquals(HookStatus.Active(1), retStatus["first"])
        assertEquals(HookStatus.Active(1), retStatus["answer"])
        assertEquals(HookStatus.Active(0), retStatus["second"])
    }

    @Test
    fun transformsOfSeveralFeaturesOnOneMethodChainAndLaterAnswersAreIgnored() {
        val first = Feature("first", "t", "s", Category.HOME, true, listOf(Rule.Method(plainRef) { Outcome.Transform { "${it}_1" } }))
        val answer = Feature("answer", "t", "s", Category.HOME, true, listOf(Rule.Method(plainRef) { Outcome.Return("ret") }))
        val second = Feature("second", "t", "s", Category.HOME, true, listOf(Rule.Method(plainRef) { Blocked.add(2); Outcome.Transform { "${it}_2" } }))
        val all = listOf(first, answer, second)
        val r = Router(all, Config(all), log)

        val outcome = r.decide(plainRef, Call(emptyList(), String::class.java)) as Outcome.Transform

        assertEquals("v_1_2", outcome.result("v"))
        val status = r.featureStatuses(installedPoints(plainRef)).associate { it.key to it.status }
        assertEquals(mapOf("first" to HookStatus.Active(0), "answer" to HookStatus.Active(0), "second" to HookStatus.Active(2)), status)
    }

    @Test
    fun whatATransformCountsIsKeptEvenWhenItLeavesTheResult() {
        val r = routerOf(listOf(Rule.Method(plainRef) { Outcome.Transform { value -> Blocked.add(1); value } }))
        val outcome = r.decide(plainRef, Call(emptyList(), String::class.java)) as Outcome.Transform

        assertEquals("v", outcome.result("v"))
        assertEquals(HookStatus.Active(1), r.featureStatuses(installedPoints(plainRef)).single().status)
    }

    @Test
    fun failureOfOneFeatureDoesNotStopTheOthersOnTheSameRoute() {
        val bad = Feature("bad", "t", "s", Category.HOME, true, listOf(Rule.Moss("r") { error("x") }))
        val good = Feature("good", "t", "s", Category.HOME, true, listOf(Rule.Moss("r") { it + 9 }))
        val c = Config(listOf(bad, good))
        val r = Router(listOf(bad, good), c, log)
        assertArrayEquals(byteArrayOf(0, 9), r.applyMoss("r", byteArrayOf(0)))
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

    @Test
    fun aRuleKeepsWhatItCountedOnlyWhenItsResultReachesTheHost() {
        val counting = Feature("count", "t", "s", Category.HOME, true, listOf(
            Rule.Moss("r") { Blocked.add(2); it + 1 },
            Rule.Kx("a.B") { Blocked.add(3) },
        ))
        val failing = Feature("fail", "t", "s", Category.HOME, true, listOf(Rule.Moss("r") { Blocked.add(5); error("x") }))
        val kxFailing = Feature("kxfail", "t", "s", Category.HOME, true, listOf(Rule.Kx("a.B") { Blocked.add(7); error("x") }))
        val all = listOf(counting, failing, kxFailing)
        val counts = BlockCounts()
        val r = Router(all, Config(all), log, counts = counts)
        r.applyMoss("r", byteArrayOf(0))
        assertEquals(2L, counts["count"])
        assertEquals(0L, counts["fail"])
        // One failing rule hands the original text back, so no rule on it counts.
        assertEquals("{}", r.applyKx("a.B", "{}", null))
        assertEquals(2L, counts["count"])
        Blocked.add(9)
        assertEquals(mapOf("count" to 2L), counts.snapshot())
    }

    @Test
    fun anAfterActionCountsOnceItRanAndOtherProcessesAddToTheStatus() {
        val ref = MethodRef("c.D", "m")
        var ran = false
        val skip = Feature("skip", "t", "s", Category.HOME, true, listOf(Rule.Method(ref) { Outcome.After { ran = true; Blocked.add(1) } }))
        val counts = BlockCounts()
        val r = Router(listOf(skip), Config(listOf(skip)), log, counts = counts)
        val after = r.decide(ref, call()) as Outcome.After
        assertEquals(0L, counts["skip"])
        after.action()
        assertTrue(ran)
        assertEquals(HookStatus.Active(5), r.featureStatuses(installedPoints(ref), mapOf("skip" to 4L)).single().status)
    }

    @Test
    fun aRuleReportTellsARuleThatNeverRanFromOneThatFoundNothing() {
        val feature = Feature(
            "f", "t", category = Category.HOME, defaultOn = true, tally = Tally.ITEMS,
            rules = listOf(
                Rule.Moss("pkg.Svc/Rpc") { it.also { Blocked.add(2) } },
                Rule.Moss("pkg.Svc/Rpc", prepare = { null }) { it },
                Rule.Moss("pkg.Svc/Rpc", prepare = { Exchange(it) }) { it.also { Blocked.add(1) } },
                Rule.Rest("/never") { it },
                Rule.Method(plainRef) { if (it.args.single() == "hit") Outcome.Return("x") else Outcome.Proceed },
                Rule.Method(extraRef, needs = "upper") { Outcome.Proceed },
                Rule.Method(oldRef, versions = Versions(until = V2)) { Outcome.Proceed },
                Rule.Method(movedRef) { Outcome.Proceed },
            ),
        )
        val features = listOf(feature, upper)
        val router = Router(features, Config(features), log, V2)
        val call = checkNotNull(router.prepareMoss("pkg.Svc/Rpc", byteArrayOf(0)))
        repeat(2) { call.reply(byteArrayOf(0)) }
        listOf("miss", "hit", "miss").forEach { router.decide(plainRef, call(it)) }
        val reports = router.ruleReports(installed + installedPoints(extraRef))
        assertEquals("a feature that is off has none", setOf("f"), reports.mapTo(HashSet()) { it.feature })
        assertEquals(
            listOf("0 moss pkg.Svc/Rpc 2 null 4 ", "1 moss pkg.Svc/Rpc 1 null 0 ", "2 moss pkg.Svc/Rpc 1 null 2 ", "3 rest /never 0 null 0 ",
                "4 method c.D.m 3 1 0 ", "5 method c.D.extra 0 0 0 needs upper", "6 method c.D.old 0 0 0 version", "7 method c.D.moved 0 0 0 unhooked"),
            reports.map { "${it.number} ${it.route} ${it.runs} ${it.hits} ${it.counted} ${it.idle}" },
        )
    }

    @Test
    fun aFailedFeatureKeepsWhereItThrewButNotForWhom() {
        val router = methodRouter(plainRef) { throw IllegalStateException("no card for BV1xx411c7mD", RuntimeException("mid=42")) }
        router.decide(plainRef, call())
        val thrown = router.thrown.single()
        assertEquals("feature f" to "IllegalStateException: no card for ***", thrown.where to thrown.error)
        assertTrue(thrown.frames.first(), thrown.frames.first().startsWith("at ") && "RouterTest" in thrown.frames.first())
        assertTrue(thrown.frames.toString(), "Caused by: java.lang.RuntimeException: mid=***" in thrown.frames)
        assertEquals(HookStatus.Failed(thrown.error), router.featureStatuses(installed).single().status)
    }

    /** The code and the source of the one event that a call of [ref] through a feature with [rule] makes. */
    private fun eventOf(ref: MethodRef, vararg args: Any?, rule: Rule.Method): Pair<EventCode, EventSource> {
        val feature = Feature("f", "t", "s", Category.HOME, true, listOf(Rule.Method(extraRef) { Outcome.Proceed }, rule))
        val events = EventLog({ 0 })
        val router = Router(listOf(feature), Config(listOf(feature)), log, sink = events)
        router.found(ref, String::class.java.getMethod("trim"))
        when (val outcome = router.decide(ref, Call(args.toList(), String::class.java, args.map { String::class.java }))) {
            is Outcome.Transform -> assertEquals("the host's own value stays", "host", outcome.result("host"))
            is Outcome.After -> outcome.action()
            else -> assertEquals(Outcome.Proceed, outcome)
        }
        assertFalse(router.live("f"))
        return events.records().single().let { it.code to it.source }
    }

    @Test
    fun aFailureSaysWhichRuleItWasAndAtWhat() {
        val source = EventSource("f", 1, plainRef.id)
        assertEquals(EventCode.RULE_LOCATED_THROWN to source, eventOf(plainRef, rule = Rule.Method(plainRef, found = { error("unusable") }) { Outcome.Proceed }))
        assertEquals(EventCode.RULE_THROWN to source, eventOf(plainRef, rule = Rule.Method(plainRef) { error("boom") }))
        assertEquals(EventCode.RULE_REJECTED to source, eventOf(plainRef, rule = Rule.Method(plainRef) { Outcome.Return(3) }))
        assertEquals(EventCode.RULE_THROWN to source, eventOf(plainRef, rule = Rule.Method(plainRef) { Outcome.Transform { error("boom") } }))
        assertEquals(EventCode.RULE_REJECTED to source, eventOf(plainRef, rule = Rule.Method(plainRef) { Outcome.Transform { 3 } }))
        assertEquals(EventCode.RULE_ACTION_THROWN to source, eventOf(plainRef, rule = Rule.Method(plainRef) { Outcome.After { error("boom") } }))
    }
}
