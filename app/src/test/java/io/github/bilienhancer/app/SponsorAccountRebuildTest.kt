package io.github.bilienhancer.app

import android.app.Application
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.bilienhancer.core.Category
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.HttpReply
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.section
import io.github.bilienhancer.core.sponsorAccountSetting
import io.github.bilienhancer.net.SponsorHttp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val OLD = "a".repeat(40)
private val NEW = "b".repeat(40)

/** The private ID as the config holds it, and the saves it has not answered yet. */
private var stored by mutableStateOf(OLD)
private val saves = ArrayList<() -> Unit>()

/** What the account dialogs show after Android built the page again. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SponsorAccountRebuildTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val originalApi = SponsorHttp.api

    @Before
    fun setUp() {
        stored = OLD
        saves.clear()
        SponsorHttp.api = SponsorApi(transport = { _, _, _, _, _ -> HttpReply(503, "") })
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Page::class.java))
    }

    @After
    fun tearDown() {
        SponsorHttp.api = originalApi
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun onPage(block: (ActivityScenario<Page>) -> Unit) =
        ActivityScenario.launch<Page>(Intent(app, Page::class.java)).use {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(sponsorAccountSetting.title))
            block(it)
        }

    private fun openAccount() {
        compose.onAllNodesWithText(sponsorAccountSetting.title).onFirst().performClick()
        compose.runOnIdle { saves.forEach { it() }; saves.clear() }
    }

    private fun text(value: Any?): String = when (value) {
        is Bundle -> value.keySet().joinToString { @Suppress("DEPRECATION") text(value.get(it)) }
        is Iterable<*> -> value.joinToString(transform = ::text)
        is State<*> -> text(value.value)
        else -> value.toString()
    }

    @Test
    fun theStoredIdIsNotInTheSavedStateOfThePage() = onPage { page ->
        compose.waitForIdle()
        val state = Bundle()
        page.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(it, state) }
        assertFalse(OLD in text(state))
    }

    @Test
    fun anIdChangedInBilibiliMeanwhileIsTheOneShown() = onPage { page ->
        openAccount()
        compose.onNodeWithText("查看私人 ID").performClick()
        assertEquals(1, shown(OLD))

        page.onActivity { it.leaving = { stored = NEW } }
        page.recreate()
        assertEquals(0, shown(OLD))
        assertEquals(1, shown(NEW))
    }

    @Test
    fun theOldIdIsCopiedOnlyOnceTheRebuiltPageHasIt() = onPage { page ->
        openAccount()
        compose.onNodeWithText("更换私人 ID").performClick()
        compose.onNode(hasSetTextAction()).performTextInput(NEW)
        compose.onNodeWithText("保存").performClick()
        page.onActivity { it.leaving = { stored = "" } }
        page.recreate()
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        compose.onNodeWithText("复制旧 ID").performClick()
        assertNull(clipboard.primaryClip)

        compose.runOnIdle { stored = OLD }
        compose.onNodeWithText("复制旧 ID").performClick()
        assertEquals(OLD, clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun aChangeThatIsSavedWhileThePageRotatesClosesItsDialog() = onPage { page ->
        openAccount()
        compose.onNodeWithText("更换私人 ID").performClick()
        compose.onNode(hasSetTextAction()).performTextInput(NEW)
        compose.onNodeWithText("保存").performClick()
        compose.onNodeWithText("确认更换").performClick()
        page.recreate()
        assertEquals(1, shown("确认更换私人 ID"))

        compose.runOnIdle {
            stored = NEW
            saves.forEach { it() }
        }
        compose.waitForIdle()
        assertEquals(0, shown("确认更换私人 ID"))
        assertNull(app.getSystemService(ClipboardManager::class.java).primaryClip)
    }

    class Page : ComponentActivity() {
        var leaving: () -> Unit = {}

        override fun onDestroy() {
            leaving()
            super.onDestroy()
        }

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                MiuixTheme {
                    CategoryDetailPage(
                        section(Features.all, Category.PLAYER)!!,
                        Link.Connected(FrameworkInfo("test", "1", 1), Features.all.associate { it.key to true }, texts = mapOf(sponsorAccountSetting.key to stored)),
                        broken = emptySet(), pending = emptySet(), onBack = {},
                        onToggle = { _, _ -> }, onIntSetting = { _, _ -> }, onLinesSetting = { _, _ -> }, onTextSetting = { _, _ -> },
                        onMultiChoiceSetting = { _, _ -> }, onModesSetting = { _, _ -> }, onBoolSetting = { _, _ -> },
                        onAccountSetting = { _, _, _, done -> saves += { done(PutResult(true)) } }, onOpenMineEditor = {},
                    )
                }
            }
        }
    }
}
