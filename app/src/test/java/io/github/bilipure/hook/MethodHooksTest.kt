package io.github.bilipure.hook

import io.github.bilipure.core.AdapterStatus
import io.github.bilipure.core.HookStatus
import io.github.bilipure.core.MethodRef
import io.github.bilipure.core.Outcome
import io.github.bilipure.core.Rule
import io.github.bilipure.fakehost.Greeter
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MethodHooksTest {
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
    private val hooks = MethodHooks(rig.xposed, rig.router, rig.log)
    private val host = Greeter()
    private val greet: Method = Greeter::class.java.getMethod("greet", String::class.java, Int::class.javaPrimitiveType)
    private val ping: Method = Greeter::class.java.getMethod("ping")

    private fun greet(name: String, times: Int) = rig.xposed.call(greet, host, name, times)

    @Test
    fun installsOneHookPerTargetEvenWhenNoFeatureIsEnabled() {
        hooks.install(testLoader)
        assertEquals(setOf(greet, ping), rig.xposed.hooks.map { it.target }.toSet())
        assertEquals(AdapterStatus.Installed, hooks.status(greetRef))
        assertEquals(AdapterStatus.Installed, hooks.status(pingRef))
    }

    @Test
    fun anEnabledFeatureAnswersTheCallWithoutRunningTheHostMethod() {
        hooks.install(testLoader)
        rig.enable("greet", "ping")
        assertEquals("a-3-String", greet("a", 3))
        assertEquals(null, rig.xposed.call(ping, host))
        assertEquals(0, host.ran)
    }

    @Test
    fun aDisabledFeatureLetsTheHostMethodRunAndTogglingNeedsNoReinstall() {
        hooks.install(testLoader)
        assertEquals("a3", greet("a", 3))
        assertEquals(1, host.ran)
        rig.enable("greet")
        assertEquals("b-4-String", greet("b", 4))
        rig.disable("greet")
        assertEquals("c5", greet("c", 5))
        assertEquals(2, host.ran)
    }

    @Test
    fun missingClassAndMissingMethodAreMissingWhileTheOtherTargetsStillWork() {
        hooks.install(testLoader)
        assertEquals(AdapterStatus.Missing("class io.github.bilipure.fakehost.Absent"), hooks.status(absentClass))
        assertEquals(AdapterStatus.Missing("method $greeter.gone(int)"), hooks.status(absentMethod))
        assertTrue(hooks.status is AdapterStatus.Missing)
        rig.enable("ping")
        assertEquals(null, rig.xposed.call(ping, host))
        assertEquals(0, host.ran)
    }

    @Test
    fun aFeatureNeedingAMissingTargetReportsMissingAndOneWithItsTargetReportsActive() {
        hooks.install(testLoader)
        rig.enable("ghost", "ping")
        val status = rig.router.featureStatuses { rule -> if (rule is Rule.Method) hooks.status(rule.target) else AdapterStatus.Installed }
            .associate { it.key to it.status }
        assertEquals(HookStatus.Missing("method: class io.github.bilipure.fakehost.Absent"), status["ghost"])
        assertEquals(HookStatus.Active(0), status["ping"])
    }

    @Test
    fun aRefusedHookIsFailedForThatTargetAlone() {
        rig.xposed.refuseHooks = true
        hooks.install(testLoader)
        val status = hooks.status(pingRef)
        assertTrue(status.toString(), status is AdapterStatus.Failed && "hook refused" in status.error)
        assertEquals(AdapterStatus.Missing("class io.github.bilipure.fakehost.Absent"), hooks.status(absentClass))
        assertTrue(hooks.status is AdapterStatus.Failed)
    }

    @Test
    fun aRuleThatThrowsFailsItsFeatureAndTheHostMethodRuns() {
        val boom = AdapterRig(listOf(AdapterRig.feature("boom", Rule.Method(pingRef) { error("kaput") })))
        val boomHooks = MethodHooks(boom.xposed, boom.router, boom.log)
        boomHooks.install(testLoader)
        boom.enable("boom")
        boom.xposed.call(ping, host)
        boom.xposed.call(ping, host)
        assertEquals(2, host.ran)
        val status = boom.router.featureStatuses { AdapterStatus.Installed }.first { it.key == "boom" }.status
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
    }

    @Test
    fun countsEveryCallThroughAHookAndLogsTheFirstHitOfAFeature() {
        hooks.install(testLoader)
        greet("a", 1)
        rig.enable("greet")
        greet("a", 1)
        greet("a", 2)
        assertEquals(3, hooks.calls)
        assertEquals(listOf("hit feature=greet route=$greeter.greet"), rig.log.infos)
        assertEquals(HookStatus.Active(2), rig.router.featureStatuses { AdapterStatus.Installed }.first { it.key == "greet" }.status)
    }
}
