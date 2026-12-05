package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.Outcome
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.foundAt
import io.github.bilienhancer.fakehost.Basket
import io.github.bilienhancer.fakehost.Greeter
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MethodPointTest {
    private val greeter = "io.github.bilienhancer.fakehost.Greeter"
    private val greetRef = MethodRef(greeter, "greet", listOf("java.lang.String", "int"))
    private val pingRef = MethodRef(greeter, "ping")
    private val absentClass = MethodRef("io.github.bilienhancer.fakehost.Absent", "ping")
    private val absentMethod = MethodRef(greeter, "gone", listOf("int"))

    private val rig = AdapterRig(
        listOf(
            AdapterRig.feature("greet", Rule.Method(greetRef) { call -> Outcome.Return("${call.args[0]}-${call.args[1]}-${call.returnType.simpleName}") }),
            AdapterRig.feature("ping", Rule.Method(pingRef) { Outcome.Return(null) }),
            AdapterRig.feature("ghost", Rule.Method(absentClass) { Outcome.Return(null) }, Rule.Method(absentMethod) { Outcome.Return(null) }),
        ),
    )
    private val points = rig.methodPoints()
    private val host = Greeter()
    private val greet: Method = Greeter::class.java.getMethod("greet", String::class.java, Int::class.javaPrimitiveType)
    private val ping: Method = Greeter::class.java.getMethod("ping")

    private fun greet(name: String, times: Int) = rig.xposed.call(greet, host, name, times)

    private fun point(ref: MethodRef) = points.single { it.id == ref.id }

    @Test
    fun aPointIsIdentifiedByItsMethodId() {
        assertEquals("$greeter.greet(java.lang.String,int)", point(greetRef).id)
        assertEquals(setOf(greetRef, pingRef, absentClass, absentMethod).map { it.id }.toSet(), points.map { it.id }.toSet())
    }

    @Test
    fun installsOneHookPerTargetEvenWhenNoFeatureIsEnabled() {
        points.scanAll()
        assertEquals(setOf(greet, ping), rig.xposed.hooks.map { it.target }.toSet())
        assertEquals(PointStatus.Installed(Locator.NAME), point(greetRef).status)
        assertEquals(PointStatus.Installed(Locator.NAME), point(pingRef).status)
    }

    @Test
    fun anEnabledFeatureAnswersTheCallWithoutRunningTheHostMethod() {
        points.scanAll()
        rig.enable("greet", "ping")
        assertEquals("a-3-String", greet("a", 3))
        assertEquals(null, rig.xposed.call(ping, host))
        assertEquals(0, host.ran)
    }

    @Test
    fun aDisabledFeatureLetsTheHostMethodRunAndTogglingNeedsNoReinstall() {
        points.scanAll()
        assertEquals("a3", greet("a", 3))
        assertEquals(1, host.ran)
        rig.enable("greet")
        assertEquals("b-4-String", greet("b", 4))
        rig.disable("greet")
        assertEquals("c5", greet("c", 5))
        assertEquals(2, host.ran)
    }

    @Test
    fun aMissingClassAndAMissingMethodAreNotFoundWhileTheOtherTargetsStillWork() {
        points.scanAll()
        assertEquals(PointStatus.NotFound("class io.github.bilienhancer.fakehost.Absent"), point(absentClass).status)
        assertEquals(PointStatus.NotFound("method $greeter.gone(int)"), point(absentMethod).status)
        rig.enable("ping")
        assertEquals(null, rig.xposed.call(ping, host))
        assertEquals(0, host.ran)
    }

    @Test
    fun aFeatureNeedingMissingTargetsIsUnhookedAndNamesThemWhileOneWithItsTargetIsActive() {
        points.scanAll()
        rig.enable("ghost", "ping")
        val status = rig.router.featureStatuses(points.statuses()).associate { it.key to it.status }
        assertEquals(HookStatus.Unhooked(listOf(absentClass.id, absentMethod.id)), status["ghost"])
        assertEquals(HookStatus.Active(0), status["ping"])
    }

    @Test
    fun aRefusedHookIsInstallFailedForThatTargetAlone() {
        rig.xposed.refuseHooks = true
        points.scanAll()
        val status = point(pingRef).status
        assertTrue(status.toString(), status is PointStatus.InstallFailed && "hook refused" in status.reason)
        assertEquals(PointStatus.NotFound("class io.github.bilienhancer.fakehost.Absent"), point(absentClass).status)
    }

    @Test
    fun aRuleThatThrowsFailsItsFeatureAndTheHostMethodRuns() {
        val boom = AdapterRig(listOf(AdapterRig.feature("boom", Rule.Method(pingRef) { error("kaput") })))
        val boomPoints = boom.methodPoints().also { it.scanAll() }
        boom.enable("boom")
        boom.xposed.call(ping, host)
        boom.xposed.call(ping, host)
        assertEquals(2, host.ran)
        val status = boom.router.featureStatuses(boomPoints.statuses()).first { it.key == "boom" }.status
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
    }

    @Test
    fun countsEveryCallThroughAPointAndLogsTheFirstHitOfAFeature() {
        points.scanAll()
        greet("a", 1)
        rig.enable("greet")
        greet("a", 1)
        greet("a", 2)
        assertEquals(3, point(greetRef).calls)
        assertEquals(0, point(pingRef).calls)
        assertEquals(listOf("hit feature=greet route=$greeter.greet"), rig.routeLog)
        assertEquals(HookStatus.Active(2), rig.router.featureStatuses(points.statuses()).first { it.key == "greet" }.status)
    }

    @Test
    fun aRenamedMethodTheScanFoundIsHookedWithTheReturnTypeItReallyHas() {
        val locations = Locations(
            "/host/base.apk", "/module/base.apk",
            mapOf(greetRef.id to foundAt("Lio/github/bilienhancer/fakehost/Greeter;->greet(Ljava/lang/String;I)Ljava/lang/String;")),
        )
        point(greetRef).scan(testLoader, locations, simulateRename = true)
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), point(greetRef).status)
        rig.enable("greet")
        assertEquals("a-3-String", greet("a", 3))
        assertEquals(0, host.ran)
    }

    @Test
    fun aScanThatFoundAConstructorForAMethodPointIsNotFound() {
        val locations = Locations(
            "/host/base.apk", "/module/base.apk",
            mapOf(pingRef.id to foundAt("Lio/github/bilienhancer/fakehost/Greeter;-><init>()V")),
        )
        point(pingRef).scan(MissesOnce(greeter), locations)
        assertEquals(PointStatus.NotFound("io.github.bilienhancer.fakehost.Greeter.<init>() is not a method"), point(pingRef).status)
    }

    private val basketClass = "io.github.bilienhancer.fakehost.Basket"
    private val basketRef = MethodRef(basketClass, "<init>", listOf("java.util.List", "int"))
    private val basket: Constructor<*> = Basket::class.java.getConstructor(List::class.java, Int::class.javaPrimitiveType)

    private fun basketRig(decide: (Call) -> Outcome): Pair<AdapterRig, List<MethodPoint>> {
        val basketRig = AdapterRig(listOf(AdapterRig.feature("basket", Rule.Method(basketRef, decide = decide))))
        val basketPoints = basketRig.methodPoints().also { it.scanAll() }
        basketRig.enable("basket")
        return basketRig to basketPoints
    }

    private fun build(rig: AdapterRig, items: List<String>, limit: Int) = rig.xposed.call(basket, null, items, limit) as Basket

    private fun featureStatus(rig: AdapterRig, points: List<MethodPoint>) =
        rig.router.featureStatuses(points.statuses()).first { it.key == "basket" }.status

    @Test
    fun aConstructorRewriteReachesTheHostConstructorWithTheNewArguments() {
        val (rig, points) = basketRig { call -> Outcome.Rewrite(listOf((call.args[0] as List<*>).filter { it != "ad" }, 9)) }
        val made = build(rig, listOf("a", "ad", "b"), 3)
        assertEquals(listOf("a", "b"), made.items)
        assertEquals(9, made.limit)
        assertEquals(HookStatus.Active(1), featureStatus(rig, points))
    }

    @Test
    fun aConstructorRuleSeesItsParameterTypesTheLoaderThatFoundItAndNoReturnType() {
        var seen: Call? = null
        val (rig, _) = basketRig { call -> seen = call; Outcome.Proceed }
        val items = listOf("a")
        val made = build(rig, items, 3)
        assertSame(items, made.items)
        val call = checkNotNull(seen)
        assertEquals(listOf(List::class.java, Int::class.javaPrimitiveType), call.params)
        assertEquals(Void.TYPE, call.returnType)
        assertSame(testLoader, call.loader)
        assertEquals(listOf(items, 3), call.args)
    }

    @Test
    fun aWatchingRuleSeesTheObjectTheMethodRunsOnAndTheHostMethodStillRuns() {
        val seen = ArrayList<Any?>()
        val watch = AdapterRig(listOf(AdapterRig.feature("watch", Rule.Method(pingRef) { call -> seen.add(call.receiver); Outcome.Watched })))
        val watchPoints = watch.methodPoints().also { it.scanAll() }
        watch.enable("watch")
        watch.xposed.call(ping, host)
        assertEquals(1, host.ran)
        assertEquals(listOf<Any?>(host), seen)
        assertEquals(HookStatus.Active(1), watch.router.featureStatuses(watchPoints.statuses()).first { it.key == "watch" }.status)
    }

    @Test
    fun aRewriteOfAPlainMethodRunsTheHostMethodWithTheNewArguments() {
        val swap = AdapterRig(listOf(AdapterRig.feature("swap", Rule.Method(greetRef) { Outcome.Rewrite(listOf("x", 9)) })))
        swap.methodPoints().scanAll()
        swap.enable("swap")
        assertEquals("x9", swap.xposed.call(greet, host, "a", 3))
        assertEquals(1, host.ran)
    }

    @Test
    fun aReturnOnAConstructorFailsTheFeatureAndTheConstructorStillRuns() {
        val (rig, points) = basketRig { Outcome.Return(null) }
        val items = listOf("a")
        val made = build(rig, items, 3)
        assertSame(items, made.items)
        assertEquals(3, made.limit)
        val status = featureStatus(rig, points)
        assertTrue(status.toString(), status is HookStatus.Failed && "constructor" in status.error)
    }

    @Test
    fun aBadRewriteFailsTheFeatureAndTheConstructorStillRunsWithTheOriginalArguments() {
        listOf(listOf<Any?>(emptyList<String>()), listOf("not a list", 1), listOf(emptyList<String>(), null)).forEach { args ->
            val (rig, points) = basketRig { Outcome.Rewrite(args) }
            val items = listOf("a")
            val made = build(rig, items, 3)
            assertSame(items, made.items)
            assertEquals(3, made.limit)
            assertTrue(featureStatus(rig, points) is HookStatus.Failed)
        }
    }

    @Test
    fun aConstructorPointIsInstalledAndAMissingConstructorIsNotFound() {
        val ghost = MethodRef(basketClass, "<init>", listOf("int"))
        val ghostRig = AdapterRig(listOf(AdapterRig.feature("ghost", Rule.Method(ghost) { Outcome.Proceed }, Rule.Method(basketRef) { Outcome.Proceed })))
        val ghostPoints = ghostRig.methodPoints().also { it.scanAll() }
        assertEquals(PointStatus.Installed(Locator.NAME), ghostPoints.single { it.id == basketRef.id }.status)
        assertEquals(PointStatus.NotFound("constructor $basketClass(int)"), ghostPoints.single { it.id == ghost.id }.status)
        assertEquals(setOf<Any>(basket), ghostRig.xposed.hooks.map { it.target }.toSet())
    }

    @Test
    fun aScanThatFoundAConstructorForAConstructorPointHooksItAndOneThatFoundAMethodDoesNot() {
        val (rig, points) = basketRig { Outcome.Proceed }
        val fresh = MethodPoint(basketRef, rig.xposed, rig.router, rig.log)
        val ctor = Locations("/host/base.apk", "/module/base.apk", mapOf(basketRef.id to foundAt("Lio/github/bilienhancer/fakehost/Basket;-><init>(Ljava/util/List;I)V")))
        fresh.scan(MissesOnce(basketClass), ctor)
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), fresh.status)
        val wrong = Locations("/host/base.apk", "/module/base.apk", mapOf(basketRef.id to foundAt("Lio/github/bilienhancer/fakehost/Greeter;->ping()V")))
        val other = MethodPoint(basketRef, rig.xposed, rig.router, rig.log)
        other.scan(MissesOnce(basketClass), wrong)
        assertEquals(PointStatus.NotFound("$greeter.ping() is not a constructor"), other.status)
        assertEquals(PointStatus.Installed(Locator.NAME), points.single().status)
    }
}
