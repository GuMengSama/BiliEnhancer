package io.github.bilienhancer.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

private const val VERTICAL = 4L

class ScreenCastTest : PlayeruniteTest() {
    class FakeInterceptInfo(
        var interceptSearchMachine: Any? = "blocked",
        val listUi: String = "keep",
    )

    class FakeGeneralResponse(
        @JvmField var data: Any?,
    )

    private val projIntercept = screenCast.rules.filterIsInstance<Rule.Rest>().single { it.path == "/x/tv/proj_intercept" }

    @Test
    fun projInterceptClearsInterceptSearchMachineWhileKeepingOtherFieldsIntact() {
        val info = FakeInterceptInfo(interceptSearchMachine = mapOf("tip" to "restricted"), listUi = "ui-value")
        val body = FakeGeneralResponse(info)

        val result = projIntercept.edit(body)

        assertSame(body, result)
        assertNull(info.interceptSearchMachine)
        assertEquals("ui-value", info.listUi)
    }

    private fun status(router: Router, key: String, points: Map<String, PointStatus> = installedPoints()) =
        router.featureStatuses(points).first { it.key == key }.status

    @Test
    fun withAllThreePlayerUnlocksOnTheRouterUnlocksAllThreeConfsAndLeavesZeroRestrictedRows() {
        val config = Config(Features.all).also {
            it.reload(
                flags(
                    Features.BACKGROUND_PLAY to true,
                    Features.SMALL_WINDOW to true,
                    Features.SCREEN_CAST to true,
                ),
            )
        }
        val router = Router(Features.all, config, RecordingLogger())

        val view = router.applyMoss(route("PlayViewUnite"), fixture(playViewDir, "copyright.bin"))
        val channels = router.applyMoss(route("PlayHalfChannels"), fixture(halfChannelsDir, "copyright.bin"))

        for (type in listOf(
            Playerunite.ConfType.BACKGROUNDPLAY,
            Playerunite.ConfType.LISTEN,
            Playerunite.ConfType.SMALLWINDOW,
            Playerunite.ConfType.CASTCONF,
        )) {
            assertArrayEquals(supported(), arcConf(view, type).toByteArray())
        }
        val background = row(channels, Playerunite.SettingType.BACKGROUND_PLAY)
        assertEquals(Playerunite.SettingItemStyle.SWITCH, background.varint(Playerunite.SettingItem.STYLE))
        assertFalse(background.has(Playerunite.SettingItem.MORE))
        assertFalse(hasControl(background))
        val small = row(channels, Playerunite.SettingType.SMALL_WINDOW)
        assertEquals(VERTICAL, small.varint(Playerunite.SettingItem.STYLE))
        assertFalse(hasControl(small))
        val cast = row(channels, Playerunite.SettingType.CAST)
        assertEquals(VERTICAL, cast.varint(Playerunite.SettingItem.STYLE))
        assertFalse(hasControl(cast))
        assertEquals(emptyList<ProtoMessage>(), rows(channels).filter(::hasControl))
        assertEquals(HookStatus.Active(0), status(router, Features.BACKGROUND_PLAY))
        assertEquals(HookStatus.Active(0), status(router, Features.SMALL_WINDOW))
        assertEquals(HookStatus.Active(0), status(router, Features.SCREEN_CAST))
    }
}
