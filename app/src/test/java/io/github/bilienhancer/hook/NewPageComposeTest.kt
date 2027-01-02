package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.fakehost.FakeFullMenu
import io.github.bilienhancer.fakehost.Link
import io.github.bilienhancer.fakehost.Panel
import kntr.common.trio.vertex.VertexContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

    @Test
    fun theSmallWindowsBarIsDrawnBeforeItsMarks() {
        val drawn = ArrayList<String>()
        val bar = NewWindowBar(testLoader) { drawn += "marks" }
        val modifier = Modifier.height(2.dp)
        assertEquals("the bar does not count as changed", bar.over(modifier), bar.over(modifier))
        onPage({ Box(bar.over(modifier) as Modifier) { Spacer(Modifier.size(2.dp).drawBehind { drawn += "bar" }) } }) { page ->
            drawn.clear()
            page.window.decorView.draw(Canvas(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)))
            assertEquals(listOf("bar", "marks"), drawn.take(2))
        }
    }

    private val layout = Class.forName("io.github.bilienhancer.fakehost.FakeFullMenuKt")
    private val painterLayout = Class.forName("io.github.bilienhancer.fakehost.FakePainterFullMenuKt")

    private var downloads by mutableStateOf(true)
    private val done = ArrayList<Any>()
    private val fullMenu = NewPageFullMenu(
        NewPageReader(log),
        listOf(
            DescLinkEntry("视频数据", "data@500", { true }) { done += it },
            DescLinkEntry("下载视频", "down@500", { downloads }) {},
        ),
    )

    @Composable
    private fun FullMenu(layout: Class<*>) {
        val content: @Composable ColumnScope.() -> Unit = { Link("播放反馈", "feedback@500", {}, Modifier) }
        @Suppress("UNCHECKED_CAST")
        val shown = fullMenu.withEntries(layout, content) as (@Composable ColumnScope.() -> Unit)? ?: content
        assertNull("the panel composes itself again with what it got", fullMenu.withEntries(layout, shown).takeIf { shown !== content })
        Panel(Modifier, shown)
    }

    @Test
    fun theFullScreenPanelEndsWithTheEntriesWhichCloseItFirst() = fullScreenPanelEndsWithTheEntries(layout)

    @Test
    fun thePanelWhoseLinksTakeAPainterGetsTheEntriesWithTheirNamedIcons() = fullScreenPanelEndsWithTheEntries(painterLayout)

    private fun fullScreenPanelEndsWithTheEntries(layout: Class<*>) {
        val close = { done += "closed" }
        onPage({ page ->
            fullMenu.opened(FakeFullMenu(VertexContext(CoroutineScope(Job()), contextAware(page))), close)
            FullMenu(layout)
        }) { page ->
            assertEquals(1, compose.onAllNodesWithText("播放反馈|feedback@500||true|").fetchSemanticsNodes().size)
            assertEquals(3, compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
            compose.onNode(hasText("视频数据|data@500||true|")).performClick()
            assertEquals(listOf<Any>("closed", page), done)
            downloads = false
            compose.waitForIdle()
            assertEquals(2, compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().size)
        }
        assertEquals(emptyList<String>(), log.warns)
    }

    @Test
    fun aPanelBuiltDifferentlyStaysAsItIs() {
        fullMenu.opened(FakeFullMenu(VertexContext(CoroutineScope(Job()), contextAware(Activity()))), {})
        repeat(2) { assertNull(fullMenu.withEntries(NewPageComposeTest::class.java, {})) }
        assertEquals(1, log.warns.size)
    }
}
