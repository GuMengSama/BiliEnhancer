package io.github.bilipure.app

import io.github.bilipure.core.Diagnostics
import io.github.bilipure.core.PointReport
import io.github.bilipure.core.PointStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ModuleStateTest {
    private val connected = Link.Connected(FrameworkInfo("LSPosed", "2.2.1", 102), emptyMap())

    private fun report(vararg statuses: PointStatus) =
        Diagnostics("p", null, "remote", null, statuses.mapIndexed { i, s -> PointReport("point$i", s, 0) }, emptyList())

    @Test
    fun withoutAFrameworkTheModuleIsInactiveWhateverTheLastReportSaid() {
        assertEquals(ModuleState.Inactive, ModuleState.of(Link.Disconnected, null))
        assertEquals(ModuleState.Inactive, ModuleState.of(Link.Disconnected, report(PointStatus.Installed)))
    }

    @Test
    fun aFrameworkWithoutAReportIsWaiting() {
        assertEquals(ModuleState.Waiting, ModuleState.of(connected, null))
    }

    @Test
    fun everyPointInstalledIsWorking() {
        assertEquals(ModuleState.Working(2), ModuleState.of(connected, report(PointStatus.Installed, PointStatus.Installed)))
    }

    @Test
    fun everyPointThatIsNotInstalledCountsAsMissing() {
        val state = ModuleState.of(
            connected,
            report(PointStatus.Installed, PointStatus.NotFound("x"), PointStatus.InstallFailed("y"), PointStatus.Pending),
        )
        assertEquals(ModuleState.Degraded(missing = 3, points = 4), state)
    }
}
