package io.github.bilienhancer.hook

import com.bilibili.nativelibrary.LibBili
import com.bilibili.nativelibrary.Rt
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SecurityDefendTest {
    private val rig = AdapterRig(registry = Features.all)
    private val methods = rig.methodPoints()
    private val start = LibBili::class.java.getMethod("d", Long::class.javaPrimitiveType, Rt::class.java)

    @Before
    fun install() {
        methods.scanAll()
    }

    private fun status() = rig.router.featureStatuses(methods.statuses()).first { it.key == Features.SECURITY_DEFEND }.status

    @Test
    fun theDefendThreadNeverReachesLibbili() {
        assertNull(rig.xposed.call(start, null, 60L, Rt()))
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun aStoredOffFlagDoesNotLetItStart() {
        rig.disable(Features.SECURITY_DEFEND)
        assertNull(rig.xposed.call(start, null, 60L, Rt()))
    }
}
