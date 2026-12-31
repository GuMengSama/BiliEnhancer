package io.github.bilienhancer.hook

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.EventLog
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Write
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ConfigWriterTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val events = EventLog({ 0 })
    private val writer = ConfigWriter(RecordingLogger(), ProviderChannel { app }, { it.run() }, { it.run() }, events)
    private val write = Write.Flag(Features.FEED_AD, true)

    private fun provide(provider: Class<out ContentProvider>) =
        ShadowContentResolver.registerProviderInternal(Contract.CONFIG_AUTHORITY, Robolectric.setupContentProvider(provider))

    private fun send(): PutResult {
        lateinit var answer: PutResult
        writer.send(write) { answer = it }
        return answer
    }

    @Test
    fun aModuleAppTheSystemKeepsAwayIsToldApartAndLogged() {
        provide(OutOfReach::class.java)
        val answer = send()
        assertFalse(answer.saved)
        assertTrue(answer.unreachable)
        send()
        val event = events.records().single()
        assertEquals(EventCode.CONFIG_NOT_DELIVERED, event.code)
        assertEquals(2L, event.count)
    }

    @Test
    fun aFailureOnTheWayIsLoggedButNotBlamedOnTheSystem() {
        for (broken in listOf(Silent::class.java, Failing::class.java)) {
            provide(broken)
            assertEquals(PutResult(false, "没有收到 BiliEnhancer 的保存确认"), send())
        }
        assertEquals(setOf(EventCode.CONFIG_NOT_DELIVERED), events.records().map { it.code }.toSet())
        assertEquals(2L, events.records().sumOf { it.count })
    }

    @Test
    fun aRefusalOfTheModuleAppKeepsItsReasonAndIsLoggedThereOnly() {
        provide(Refusing::class.java)
        assertEquals(PutResult(false, "框架未连接"), send())
        assertTrue(events.records().isEmpty())
    }

    @Test
    fun aModuleAppThatDoesNotOpenIsLogged() {
        val refusing = object : Activity() {
            override fun startActivity(intent: Intent?) = throw ActivityNotFoundException()
        }
        assertFalse(ModuleApp(RecordingLogger(), sink = events).openSettings(refusing))
        assertEquals(EventCode.MODULE_NOT_OPENED, events.records().single().code)
    }

    private val main = ArrayList<Runnable>()
    private val steps = ArrayList<String>()
    private val waiting = ConfigWriter(RecordingLogger(), { PutResult(false) }, { it.run() }, { main.add(it) })

    private fun flush() = main.toList().also { main.clear() }.forEach { it.run() }

    @Test
    fun aTaskRunsOnTheMainThreadAfterEveryAnswerBeforeIt() {
        repeat(2) { waiting.send(write) { steps += "answer" } }
        waiting.afterWrites { steps += "task" }
        assertEquals(emptyList<String>(), steps)
        flush()
        assertEquals(listOf("answer", "answer", "task"), steps)
    }

    @Test
    fun onlyTheLastTaskAskedForRunsAndNoneOnceCancelled() {
        waiting.afterWrites { steps += "first" }
        waiting.send(write) { steps += "answer" }
        waiting.afterWrites { steps += "second" }
        flush()
        assertEquals("the first would not wait for the write", listOf("answer", "second"), steps)

        waiting.send(write) { waiting.cancelAwaited() }
        waiting.afterWrites { steps += "cancelled" }
        flush()
        waiting.afterWrites { steps += "third" }
        flush()
        assertEquals(listOf("answer", "second", "third"), steps)
    }

    class Refusing : Answering({
        Bundle().apply {
            putBoolean(Contract.EXTRA_SAVED, false)
            putString(Contract.EXTRA_REASON, "框架未连接")
        }
    })

    /** Fails as Android does for a provider the caller may not reach. Robolectric answers with an empty bundle when there is none. */
    class OutOfReach : Answering({ throw IllegalArgumentException("Unknown authority ${Contract.CONFIG_AUTHORITY}") })

    class Silent : Answering({ null })

    class Failing : Answering({ throw IllegalStateException("broken") })

    abstract class Answering(private val answer: () -> Bundle?) : ContentProvider() {
        override fun onCreate() = true
        override fun call(method: String, arg: String?, extras: Bundle?) = answer()
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
