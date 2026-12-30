package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.bilibili.lib.homepage.widget.TabHost
import io.github.bilienhancer.core.Config
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Router
import io.github.bilienhancer.core.flags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(application = Application::class)
class FloatingBottomBarTest {
    private val ids = listOf("bottom_navigation", "content", "container", "bottom_tab_divider", "tab_background", "home_publish_icon", "home_garb_navigation_background")
        .withIndex().associate { (i, name) -> name to 0x7f090001 + i }

    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private val context: Context = object : ContextWrapper(activity) {
        @Suppress("DEPRECATION")
        private val res = object : Resources(activity.assets, activity.resources.displayMetrics, activity.resources.configuration) {
            override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int = ids[name] ?: 0
        }

        override fun getResources(): Resources = res
    }

    private fun <T : View> T.id(name: String) = apply { id = ids.getValue(name) }

    private fun tab() = FrameLayout(context).apply {
        addView(View(context).id("home_publish_icon").apply { visibility = View.GONE })
    }

    private val log = RecordingLogger()

    private fun home(tabs: List<View>, lift: Int): Pair<FrameLayout, TabHost> {
        val container = LinearLayout(context).id("container")
        for (tab in tabs) container.addView(tab, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        val skin = View(context).id("tab_background").apply { visibility = View.GONE }
        val bar = TabHost(context, container, skin, lift).id("bottom_navigation")
        bar.addView(View(context).id("bottom_tab_divider"))
        val root = FrameLayout(context)
        root.addView(FrameLayout(context).id("content"))
        root.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, 100))
        return root to bar
    }

    private fun bind(root: View) {
        val config = Config(Features.all).apply { reload(flags(Features.FLOATING_BOTTOM_BAR to true)) }
        bindFloatingBottomBar(root, Router(Features.all, config, log))
    }

    /** What ViewRootImpl does with a frame: lay out what asked for it, then draw unless a listener holds the frame back. */
    private fun frame(root: View, bar: View): Boolean {
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1080, 1920)
        return !bar.viewTreeObserver.dispatchOnPreDraw()
    }

    @Test
    fun aHostThatLiftsItsTabsOnEveryMeasureStillGetsToDraw() {
        val lift = 20
        val tabs = List(4) { tab() }
        val (root, bar) = home(tabs, lift)
        activity.setContentView(root)
        bind(root)

        val drawn = (1..10).map { frame(root, bar) }
        assertEquals(emptyList<String>(), log.errors)
        assertTrue("frames drawn: $drawn", drawn.takeLast(5).all { it })
        assertEquals("the lift is evened out", listOf(lift / 2f), tabs.map { it.translationY }.distinct())
    }

    @Test
    fun theSkinInTheGestureAreaIsCoveredWhileTheBarFloats() {
        val (root, bar) = home(List(4) { tab() }, 0)
        val edge = View(context).id("home_garb_navigation_background")
        val window = FrameLayout(context)
        window.addView(edge)
        window.addView(root)
        activity.setContentView(window)
        bind(root)
        assertEquals(emptyList<String>(), log.errors)
        assertEquals(Color.WHITE, (edge.foreground as ColorDrawable).color)

        (bar.parent as FrameLayout).removeView(bar)
        assertNull(edge.foreground)
    }

    @Test
    fun aSkinAppliedWhileTheBarFloatsLeavesTheTabsTheirHeight() {
        val tabs = List(4) { tab() }
        val (root, bar) = home(tabs, 0)
        activity.setContentView(root)
        bind(root)
        repeat(3) { frame(root, bar) }

        bar.findViewById<View>(ids.getValue("tab_background")).visibility = View.VISIBLE
        val container = bar.findViewById<View>(ids.getValue("container"))
        container.background = ColorDrawable(Color.YELLOW)
        for (tab in tabs) tab.requestLayout() // for their new icons
        repeat(3) { frame(root, bar) }

        assertEquals(emptyList<String>(), log.errors)
        assertEquals(bar.height, container.height)
    }
}
