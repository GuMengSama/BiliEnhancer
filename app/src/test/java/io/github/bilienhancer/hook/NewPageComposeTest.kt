package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.em
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.RecordingLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewPageComposeTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val log = RecordingLogger()

    @Before
    fun registerPage() {
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
    }

    private fun onPage(content: @Composable (Activity) -> Unit, test: (Activity) -> Unit) {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var page: Activity
            scenario.onActivity { activity ->
                page = activity
                activity.setContent { content(activity) }
            }
            compose.waitForIdle()
            test(page)
        }
    }

    private val hostLabel = mapOf("host" to InlineTextContent(Placeholder(1.em, 1.em, PlaceholderVerticalAlign.Center)) {})

    /** As the host composes it: a function of its own, whose caller hands it the title's text. */
    @Composable
    private fun Headline(title: NewPageTitle, text: String) {
        val args = listOf(AnnotatedString(text), 0L, true, 0, hostLabel, {}, Modifier, currentComposer, 0)
        val drawn = if (on) title.withBadge(testLoader, args) ?: args else args
        if (on) assertNull("the title composes itself again with what it got", title.withBadge(testLoader, drawn).takeIf { drawn !== args })
        @Suppress("UNCHECKED_CAST")
        BasicText(drawn[0] as AnnotatedString, inlineContent = drawn[4] as Map<String, InlineTextContent>)
        inline = (drawn[4] as Map<*, *>).size
    }

    private var inline = 0

    /** Whether the feature is on, so that its rule runs. */
    private var on = true

    @Test
    fun theTitleGetsItsBadgeLateFollowsTheVideoAndLosesItAgain() {
        var labelled: Activity? = null
        var text by mutableStateOf("视频一")
        val title = NewPageTitle(NewPageReader(log)) { it === labelled }
        onPage({ Headline(title, text) }) { page ->
            fun label(activity: Activity?) {
                labelled = activity
                title.refresh()
                compose.waitForIdle()
            }
            compose.onNodeWithText("视频一", substring = true).assertTextEquals("视频一")
            label(page)
            compose.onNodeWithText("视频一", substring = true).assertTextEquals("赞助/恰饭视频一")
            assertEquals(2, inline)
            text = "视频二"
            compose.onNodeWithText("视频二", substring = true).assertTextEquals("赞助/恰饭视频二")
            on = false
            label(null)
            compose.onNodeWithText("视频二", substring = true).assertTextEquals("视频二")
            on = true
            label(page)
            compose.onNodeWithText("视频二", substring = true).assertTextEquals("赞助/恰饭视频二")
            label(null)
            compose.onNodeWithText("视频二", substring = true).assertTextEquals("视频二")
            label(Activity())
            compose.onNodeWithText("视频二", substring = true).assertTextEquals("视频二")
        }
        assertEquals(emptyList<String>(), log.warns)
    }
}
