package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Blocked
import io.github.bilienhancer.core.Call
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Locations
import io.github.bilienhancer.core.Locator
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.NewPage
import io.github.bilienhancer.core.Outcome
import io.github.bilienhancer.core.PointStatus
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.SHUMENG_SWITCH
import io.github.bilienhancer.core.foundAt
import io.github.bilienhancer.fakehost.Basket
import io.github.bilienhancer.fakehost.Greeter
import io.github.bilienhancer.fakehost.MaterialBarLambda
import io.github.bilienhancer.fakehost.SeekBarLambda
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Test

class MethodPointTest {
    private val greeter = "io.github.bilienhancer.fakehost.Greeter"
    private val greetRef = MethodRef(greeter, "greet", listOf("java.lang.String", "int"))
    private val pingRef = MethodRef(greeter, "ping")

    private val rig = AdapterRig(
        listOf(
            AdapterRig.feature("greet", Rule.Method(greetRef) { call -> Outcome.Return("${call.args[0]}-${call.args[1]}-${call.returnType.simpleName}") }),
            AdapterRig.feature("ping", Rule.Method(pingRef) { Outcome.Return(null) }),
        ),
    )
    private val points = rig.methodPoints()
    private val host = Greeter()
    private val greet: Method = Greeter::class.java.getMethod("greet", String::class.java, Int::class.javaPrimitiveType)
    private val ping: Method = Greeter::class.java.getMethod("ping")

    private fun greet(name: String, times: Int) = rig.xposed.call(greet, host, name, times)

    private fun point(ref: MethodRef) = points.single { it.id == ref.id }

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
        val (rig, points) = basketRig { call ->
            val items = call.args[0] as List<*>
            val kept = items.filter { it != "ad" }
            Blocked.add(items.size - kept.size)
            Outcome.Rewrite(listOf(kept, 9))
        }
        val made = build(rig, listOf("a", "ad", "b"), 3)
        assertEquals(listOf("a", "b"), made.items)
        assertEquals(9, made.limit)
        assertEquals(HookStatus.Active(1), featureStatus(rig, points))
    }

    @Test
    fun aWatchingRuleSeesTheObjectTheMethodRunsOnAndTheHostMethodStillRuns() {
        val seen = ArrayList<Any?>()
        val watch = AdapterRig(listOf(AdapterRig.feature("watch", Rule.Method(pingRef) { call -> seen.add(call.receiver); Blocked.add(1); Outcome.Watched })))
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
    fun aScanThatFoundAConstructorForAConstructorPointHooksItAndOneThatFoundAMethodDoesNot() {
        val (rig, points) = basketRig { Outcome.Proceed }
        val fresh = MethodPoint(basketRef, rig.xposed, rig.router, rig.log)
        val ctor = Locations("/host/base.apk", "/module/base.apk", mapOf(basketRef.id to foundAt("Lio/github/bilienhancer/fakehost/Basket;-><init>(Ljava/util/List;I)V")))
        fresh.scan(MissesOnce(basketClass), ctor)
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), fresh.status)
        val wrong = Locations("/host/base.apk", "/module/base.apk", mapOf(basketRef.id to foundAt("Lio/github/bilienhancer/fakehost/Greeter;->ping()V")))
        val other = MethodPoint(basketRef, rig.xposed, rig.router, rig.log)
        other.scan(MissesOnce(basketClass), wrong)
        assertEquals(PointStatus.NotFound("$greeter.ping() is not a constructor", scanned = true), other.status)
        assertEquals(PointStatus.Installed(Locator.NAME), points.single().status)
    }

    /** A host that lacks the classes [hidden]. */
    private class Without(private val hidden: Set<String>) : ClassLoader(testLoader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> =
            if (name in hidden) throw ClassNotFoundException(name) else super.loadClass(name, resolve)
    }

    @Test
    fun theShumengSwitchIsHookedBeforeAnyScanByTheNameEachVersionHas() {
        val names = listOf("g7g0", "eug0", "f9h0", "pvg0", "kntr.base.fingerprint2.config.Fingerprint2Feature")
        for (name in names) {
            val rig = AdapterRig(emptyList())
            val point = MethodPoint(SHUMENG_SWITCH, rig.xposed, rig.router, rig.log)
            point.scan(Without(names.toSet() - name), locations = null)
            assertEquals(name, PointStatus.Installed(Locator.NAME), point.status)
            assertEquals(listOf(name), rig.xposed.hooks.map { it.target.declaringClass.name })
        }
        val point = MethodPoint(SHUMENG_SWITCH, rig.xposed, rig.router, rig.log)
        point.scan(Without(names.toSet()), locations = null)
        assertEquals(PointStatus.NotFound("constructor puh0(IDeviceDecision)"), point.status)
    }

    /** 9.25, whose `puh0` is the switch: the [g7g0] of the tests under that name. */
    private class SwitchNamedPuh0 : ClassLoader(testLoader) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name != "puh0") return super.loadClass(name, resolve)
            findLoadedClass(name)?.let { return it }
            val bytes = testLoader.getResourceAsStream("g7g0.class")!!.use { it.readBytes() }
            val renamed = String(bytes, Charsets.ISO_8859_1).replace("g7g0", name).toByteArray(Charsets.ISO_8859_1)
            return defineClass(name, renamed, 0, renamed.size)
        }
    }

    @Test
    fun theShumengSwitchIsHookedByItsOwnNameBeforeTheOthers() {
        val point = MethodPoint(SHUMENG_SWITCH, rig.xposed, rig.router, rig.log)
        point.scan(SwitchNamedPuh0(), locations = null)
        assertEquals(PointStatus.Installed(Locator.NAME), point.status)
        assertEquals(listOf("puh0"), rig.xposed.hooks.map { it.target.declaringClass.name })
    }

    private fun bar(type: Class<*>) = NewPage.bar.copy(className = type.name)

    @Test
    fun theProgressBarIsTakenByNameOnlyFromTheLambdaThatDrawsIt() {
        val point = MethodPoint(bar(SeekBarLambda::class.java), rig.xposed, rig.router, rig.log)
        point.scan(testLoader)
        assertEquals(PointStatus.Installed(Locator.NAME), point.status)
    }

    @Test
    fun aLambdaThatTookTheProgressBarsNameLeavesItToTheFingerprint() {
        val ref = bar(MaterialBarLambda::class.java)
        val point = MethodPoint(ref, rig.xposed, rig.router, rig.log)
        point.scan(testLoader)
        assertEquals(PointStatus.NotFound("class ${ref.className} with a field of androidx.compose.ui.graphics.Path"), point.status)
        val found = foundAt("Lio/github/bilienhancer/fakehost/SeekBarLambda;->invoke(Ljava/lang/Object;)Ljava/lang/Object;")
        point.scan(testLoader, Locations("/host/base.apk", "/module/base.apk", mapOf(ref.id to found)))
        assertEquals(PointStatus.Installed(Locator.FINGERPRINT), point.status)
        assertEquals(listOf<Class<*>>(SeekBarLambda::class.java), rig.xposed.hooks.map { it.target.declaringClass })
    }
}
