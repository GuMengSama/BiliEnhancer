package io.github.bilienhancer.hook

import com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HookStatus
import io.github.bilienhancer.core.Players
import io.github.bilienhancer.core.Rule
import io.github.bilienhancer.core.SponsorSkip
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tv.danmaku.biliplayerv2.PlayerContainer
import tv.danmaku.biliplayerv2.widget.AbsFunctionWidget

class SponsorSkipTest {
    private class Recorder : Players {
        val bars = ArrayList<Pair<Any, Any>>()
        val widgets = ArrayList<Any>()
        var lineWidget = true
        var failure: Throwable? = null

        override fun seekBar(bar: Any, container: Any) {
            failure?.let { throw it }
            bars.add(bar to container)
        }

        override fun functionWidget(widget: Any): Boolean {
            widgets.add(widget)
            return lineWidget
        }
    }

    private class Widget : AbsFunctionWidget()

    private class Container : PlayerContainer()

    private val rig = AdapterRig(registry = Features.all).also { it.enable(Features.SPONSOR_SKIP) }
    private val points = rig.methodPoints().also { it.scanAll() }
    private val players = Recorder()
    private val bind = PlayerSeekWidget3::class.java.getMethod("bindPlayerContainer", PlayerContainer::class.java)
    private val show = AbsFunctionWidget::class.java.getMethod("onWidgetShow")

    @Before
    fun install() {
        SponsorSkip.players = players
    }

    @After
    fun uninstall() {
        SponsorSkip.players = null
    }

    private fun status() = rig.router.featureStatuses(points.statuses()).first { it.key == Features.SPONSOR_SKIP }.status

    @Test
    fun theFeatureIsOffByDefaultAndWatchesTheSeekWidgetAndTheFunctionWidgetBase() {
        val feature = checkNotNull(Features.byKey(Features.SPONSOR_SKIP))
        assertFalse(feature.defaultOn)
        assertEquals(
            listOf(
                "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3.bindPlayerContainer(tv.danmaku.biliplayerv2.PlayerContainer)",
                "tv.danmaku.biliplayerv2.widget.AbsFunctionWidget.onWidgetShow()",
            ),
            feature.rules.map { (it as Rule.Method).point },
        )
        assertEquals(HookStatus.Active(0), status())
    }

    @Test
    fun aBoundSeekWidgetGoesToThePlayersWithItsContainerAndStillBinds() {
        val widget = PlayerSeekWidget3()
        val container = Container()
        rig.xposed.call(bind, widget, container)
        assertEquals(1, players.bars.size)
        assertSame(widget, players.bars[0].first)
        assertSame(container, players.bars[0].second)
        assertSame(container, widget.container)
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun aShownFunctionWidgetGoesToThePlayersAndStillShows() {
        val widget = Widget()
        rig.xposed.call(show, widget)
        assertEquals(listOf<Any>(widget), players.widgets)
        assertEquals(1, widget.shown)
        assertEquals(HookStatus.Active(1), status())
    }

    @Test
    fun aFunctionWidgetThePlayersDoNotTakeIsNoHit() {
        players.lineWidget = false
        val widget = Widget()
        repeat(3) { rig.xposed.call(show, widget) }
        assertEquals(3, widget.shown)
        assertEquals(HookStatus.Active(0), status())
    }

    @Test
    fun withNoPlayersNothingHappensAndTheHostMethodRuns() {
        SponsorSkip.players = null
        val widget = Widget()
        rig.xposed.call(show, widget)
        rig.xposed.call(bind, PlayerSeekWidget3(), Container())
        assertEquals(1, widget.shown)
        assertEquals(HookStatus.Active(0), status())
    }

    @Test
    fun aSwitchedOffFeatureHooksNothingAndTurnsBackOnWithoutAReinstall() {
        rig.disable(Features.SPONSOR_SKIP)
        val widget = Widget()
        rig.xposed.call(show, widget)
        assertTrue(players.widgets.isEmpty())
        assertEquals(1, widget.shown)
        rig.enable(Features.SPONSOR_SKIP)
        rig.xposed.call(show, widget)
        assertEquals(listOf<Any>(widget), players.widgets)
    }

    @Test
    fun aPlayersFailureFailsTheFeatureOnceAndTheHostMethodStillRuns() {
        players.failure = IllegalStateException("kaput")
        val widget = PlayerSeekWidget3()
        val container = Container()
        rig.xposed.call(bind, widget, container)
        rig.xposed.call(bind, widget, container)
        assertSame(container, widget.container)
        val status = status()
        assertTrue(status.toString(), status is HookStatus.Failed && "kaput" in status.error)
        assertEquals(1, rig.log.errors.size)
        rig.xposed.call(show, Widget())
        assertTrue(players.widgets.isEmpty())
    }
}
