package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SponsorTitleBadgeTest {
    private val names = mapOf(1 to "title", 2 to "arrow")

    private class Host(base: Context, private val names: Map<Int, String>) : ContextWrapper(base) {
        @Suppress("DEPRECATION")
        private val resources = object : Resources(base.assets, base.resources.displayMetrics, base.resources.configuration) {
            override fun getResourceEntryName(id: Int) = names[id] ?: throw NotFoundException()
        }

        override fun getResources() = resources
    }

    @Test
    fun aTitleThatWasThereBeforeTheFeatureGetsTheBadgeAndNoOtherTitleDoes() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = Host(activity, names)
        fun title(text: String) = TextView(host).apply { id = 1; this.text = text }
        val main = title("视频")
        val other = title("相关推荐")
        activity.setContentView(LinearLayout(host).apply {
            addView(LinearLayout(host).apply { addView(other) })
            addView(LinearLayout(host).apply { addView(main); addView(ImageView(host).apply { id = 2 }) })
        })
        val badge = SponsorTitleBadge()
        badge.update(activity, true)
        assertEquals("赞助/恰饭视频", main.text.toString())
        assertEquals("相关推荐", other.text.toString())
        badge.update(activity, false)
        assertEquals("视频", main.text.toString())
    }
}
