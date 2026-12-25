package io.github.bilienhancer.hook

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import androidx.preference.Preference
import androidx.preference.PreferenceScreen
import org.junit.Assert.assertEquals
import org.junit.Test

class HostWidgetsTest {
    private val loader = javaClass.classLoader!!
    private val widgets = HostWidgets(loader, HostPreferences(loader))

    private fun screen(vararg layouts: Pair<String, Int>): PreferenceScreen {
        @Suppress("DEPRECATION")
        val res = object : Resources(null, null, null) {
            override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int =
                if (defType == "layout") layouts.toMap()[name] ?: 0 else 0
        }
        val context: Context = object : ContextWrapper(null) {
            override fun getResources(): Resources = res
        }
        return PreferenceScreen(context)
    }

    private fun layoutOf(screen: PreferenceScreen, title: String?) = (widgets.category(screen, "k", title) as Preference).layoutResource

    @Test
    fun aTitledGroupTakesTheHostsTitleLayoutAndABareGapKeepsItsOwn() {
        val screen = screen("bili_app_layout_preference_category_title" to 5)
        assertEquals(5, layoutOf(screen, "倍速"))
        assertEquals(0, layoutOf(screen, null))
    }

    @Test
    fun aHostWithoutTheTitleLayoutKeepsTheGap() {
        assertEquals(0, layoutOf(screen(), "倍速"))
    }
}
