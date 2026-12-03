package io.github.bilipure.hook

import io.github.bilipure.core.HookStatus
import io.github.bilipure.core.Locations
import io.github.bilipure.core.Locator
import io.github.bilipure.core.MethodRef
import io.github.bilipure.core.Outcome
import io.github.bilipure.core.PointStatus
import io.github.bilipure.core.Rule
import io.github.bilipure.core.foundAt
import io.github.bilipure.fakehost.Greeter
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MethodPointTest {
    private val greeter = "io.github.bilipure.fakehost.Greeter"
    private val greetRef = MethodRef(greeter, "greet", listOf("java.lang.String", "int"))
    private val pingRef = MethodRef(greeter, "ping")
    private val absentClass = MethodRef("io.github.bilipure.fakehost.Absent", "ping")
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
        assertEquals(PointStatus.NotFound("class io.github.bilipure.fakehost.Absent"), point(absentClass).status)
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
        assertEquals(PointStatus.NotFound("class io.github.bilipure.fakehost.Absent"), point(absentClass).status)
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
            mapOf(greetRef.id to foundAt("Lio/github/bilipure/fakehost/Greeter;->greet(Ljava/lang/String;I)Ljava/lang/String;")),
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
            mapOf(pingRef.id to foundAt("Lio/github/bilipure/fakehost/Greeter;-><init>()V")),
        )
        point(pingRef).scan(MissesOnce(greeter), locations)
        assertEquals(PointStatus.NotFound("io.github.bilipure.fakehost.Greeter.<init>() is not a method"), point(pingRef).status)
    }
}
