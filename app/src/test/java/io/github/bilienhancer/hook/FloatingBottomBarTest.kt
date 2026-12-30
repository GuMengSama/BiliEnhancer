package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config as RobolectricConfig

@RunWith(RobolectricTestRunner::class)
@RobolectricConfig(application = Application::class)
class FloatingBottomBarTest {
    private val ids = listOf("bottom_navigation", "content", "container", "bottom_tab_divider", "tab_background", "home_publish_icon")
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

    @Test
    fun aHostThatLiftsItsTabsOnEveryMeasureStillGetsToDraw() {
        val lift = 20
        val tabs = List(4) { tab() }
        val container = LinearLayout(context).id("container")
        for (tab in tabs) container.addView(tab, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        val bar = TabHost(context, container, lift).id("bottom_navigation")
        bar.addView(View(context).id("bottom_tab_divider"))
        bar.addView(View(context).id("tab_background"))
        val root = FrameLayout(context)
        root.addView(FrameLayout(context).id("content"))
        root.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, 100))
        val config = Config(Features.all).apply { reload(flags(Features.FLOATING_BOTTOM_BAR to true)) }
        val log = RecordingLogger()
        activity.setContentView(root)

        bindFloatingBottomBar(root, Router(Features.all, config, log))

        // What ViewRootImpl does with each frame: lay out what asked for it, then draw unless a listener holds the frame back.
        val drawn = (1..10).map {
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1080, 1920)
            !bar.viewTreeObserver.dispatchOnPreDraw()
        }
        assertEquals(emptyList<String>(), log.errors)
        assertTrue("frames drawn: $drawn", drawn.takeLast(5).all { it })
        assertEquals("the lift is evened out", listOf(lift / 2f), tabs.map { it.translationY }.distinct())
    }
}
