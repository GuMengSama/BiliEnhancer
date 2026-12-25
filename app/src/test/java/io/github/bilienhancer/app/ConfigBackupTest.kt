package io.github.bilienhancer.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.core.net.toUri
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.bilienhancer.core.ConfigFile
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Region
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h914dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConfigBackupTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val framework = FakeFramework()
    private val server = "https://private.example"
    private val file = "content://files/config.json".toUri()

    @Before
    fun connect() {
        framework.connect()
        val text = ConfigFile.encode(Features.all, mapOf(Features.SPLASH_AD to true, Region.TH.server.key to server))
        shadowOf(app.contentResolver).registerInputStreamSupplier(file) { text.byteInputStream() }
    }

    @After
    fun disconnect() = framework.disconnect()

    private fun waitFor(what: String, condition: () -> Boolean) = compose.waitUntil(what, 20_000L) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun asking() = compose.onAllNodesWithText("导入配置？").fetchSemanticsNodes().size == 1

    @Test
    fun aPickedFileIsStillAskedAboutAfterRotationAndItsContentIsNotInTheSavedState() {
        ActivityScenario.launch(SettingsActivity::class.java).use { page ->
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("导入配置"))
            compose.onNodeWithText("导入配置").performClick()
            page.onActivity {
                val picker = shadowOf(it).nextStartedActivityForResult
                shadowOf(it).receiveResult(picker.intent, Activity.RESULT_OK, Intent().setData(file))
            }
            waitFor("the import is asked about") { asking() }
            page.onActivity { assertFalse(server in textOf(it)) }

            RuntimeEnvironment.setQualifiers("w914dp-h411dp-land")
            page.recreate()
            waitFor("the import is asked about again") { asking() }
            compose.onNodeWithText("导入").performClick()
            waitFor("the file is imported") { framework.stored[Region.TH.server.key] == server }
            assertEquals(true, framework.stored[Features.SPLASH_AD])

            page.recreate()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse("a settled import is not asked about again", asking())
        }
    }

    /** What the system would keep of [activity], as text in either encoding a parcel uses. */
    private fun textOf(activity: Activity): String {
        val state = Bundle()
        InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(activity, state)
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(state)
            val bytes = parcel.marshall()
            return String(bytes, Charsets.UTF_16LE) + String(bytes.drop(1).toByteArray(), Charsets.UTF_16LE) + String(bytes, Charsets.ISO_8859_1)
        } finally {
            parcel.recycle()
        }
    }
}
