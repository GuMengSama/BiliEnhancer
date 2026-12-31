package io.github.bilienhancer.hook

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.RecordingLogger
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.sponsorAccountSetting
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorUserIdStoreTest {
    private class MemoryPrefs : SharedPreferences {
        val data = LinkedHashMap<String, Any>()

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = also {
                if (value == null) data.remove(key) else data[key] = value
            }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = also { data[key] = value }
            override fun putLong(key: String, value: Long) = also { data[key] = value }
            override fun putFloat(key: String, value: Float) = also { data[key] = value }
            override fun putBoolean(key: String, value: Boolean) = also { data[key] = value }
            override fun remove(key: String) = also { data.remove(key) }
            override fun clear() = also { data.clear() }
            override fun commit() = true
            override fun apply() {}
        }

        override fun getAll(): MutableMap<String, *> = data
        override fun getString(key: String, defValue: String?) = data[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long) = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float) = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = data[key] as? Boolean ?: defValue
        override fun contains(key: String) = key in data
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {}
    }

    private class PrefsContext(val prefs: MemoryPrefs) : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    @Test
    fun remoteIdWinsOverLocalAndCachesLocally() {
        val log = RecordingLogger()
        val sent = ArrayList<Write>()
        val writer = ConfigWriter(log, { sent += it; PutResult(true) }, Executor { it.run() }, Executor { it.run() })
        val prefs = MemoryPrefs().apply { data["private_user_id"] = "local-old-id" }
        val ctx = PrefsContext(prefs)
        val store = SponsorUserIdStore(writer, log, remoteConnected = { true }, readRemote = { "remote-real-id" })

        assertEquals("remote-real-id", store.resolve(ctx))
        assertEquals("remote-real-id", prefs.getString("private_user_id", null))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun saveKeepsPendingOverrideUntilRemoteCatchesUpAndRevertsOnFailure() {
        val log = RecordingLogger()
        val sent = ArrayList<Write>()
        val mainQueue = ArrayList<Runnable>()
        var reply = PutResult(true)
        var remote = "old-remote-id"
        val writer = ConfigWriter(log, { sent += it; reply }, Executor { it.run() }, Executor { mainQueue += it })
        val prefs = MemoryPrefs()
        val ctx = PrefsContext(prefs)
        val store = SponsorUserIdStore(writer, log, remoteConnected = { true }, readRemote = { remote })

        assertEquals("old-remote-id", store.resolve(ctx))

        // Successful save: remote hasn't reloaded yet, resolve() must still return new ID
        var doneResult: Pair<Boolean, String?>? = null
        store.save(ctx, "new-imported-id") { ok, reason -> doneResult = ok to reason }
        assertEquals("new-imported-id", store.resolve(ctx))
        while (mainQueue.isNotEmpty()) mainQueue.removeAt(0).run()
        assertEquals(true to null, doneResult)
        assertEquals("new-imported-id", store.resolve(ctx))
        assertEquals("new-imported-id", prefs.getString("private_user_id", null))

        // Once remote catches up, subsequent remote changes work normally
        remote = "new-imported-id"
        assertEquals("new-imported-id", store.resolve(ctx))
        remote = "another-remote-id"
        assertEquals("another-remote-id", store.resolve(ctx))

        // Failed save: pendingOverride clears and resolve() falls back to remote without clobbering
        reply = PutResult(false, "框架未连接")
        store.save(ctx, "failed-id") { ok, reason -> doneResult = ok to reason }
        while (mainQueue.isNotEmpty()) mainQueue.removeAt(0).run()
        assertEquals(false to "框架未连接", doneResult)
        assertEquals("another-remote-id", store.resolve(ctx))
        assertEquals("new-imported-id", sent.first().let { (it as Write.Text).text })
        assertEquals(sponsorAccountSetting.key, sent.first().key)
    }

    @Test
    fun onlyAnIdTheUserSavedCancelsTheRestartWhenItIsRefused() {
        val mainQueue = ArrayList<Runnable>()
        val writer = ConfigWriter(RecordingLogger(), { PutResult(false, "no") }, Executor { it.run() }, Executor { mainQueue += it })
        val context = PrefsContext(MemoryPrefs())
        val store = SponsorUserIdStore(writer, RecordingLogger(), remoteConnected = { true }, readRemote = { "" })
        var restarts = 0
        fun restart() {
            writer.afterWrites { restarts++ }
            mainQueue.toList().also { mainQueue.clear() }.forEach { it.run() }
        }
        store.resolve(context)
        assertEquals("the sync is under way", 1, mainQueue.size)
        restart()
        assertEquals(1, restarts)
        store.save(context, "new-private-user-id-0123456789")
        restart()
        assertEquals(1, restarts)
    }

    @Test
    fun disconnectedRemoteDoesNotPushGeneratedIdToModule() {
        val log = RecordingLogger()
        val sent = ArrayList<Write>()
        val writer = ConfigWriter(log, { sent += it; PutResult(true) }, Executor { it.run() }, Executor { it.run() })
        val prefs = MemoryPrefs()
        val ctx = PrefsContext(prefs)
        var connected = false
        val store = SponsorUserIdStore(writer, log, remoteConnected = { connected }, readRemote = { "" })

        val generated = store.resolve(ctx)
        assertTrue(generated.length >= 30)
        assertTrue("must not push while remote is disconnected", sent.isEmpty())

        // Once connected and remote is confirmed empty, local ID syncs exactly once
        connected = true
        assertEquals(generated, store.resolve(ctx))
        assertEquals(1, sent.size)
        assertEquals(Write.Text(sponsorAccountSetting.key, generated, onlyIfUnset = true), sent.single())

        assertEquals(generated, store.resolve(ctx))
        assertEquals("must not re-send on every resolve", 1, sent.size)
        assertFalse(log.warns.any { it.contains("failed") })
    }

    @Test
    fun pendingOverrideDoesNotMaskANewerModuleId() {
        val log = RecordingLogger()
        val mainQueue = ArrayList<Runnable>()
        var remote = "pre-save-id"
        val writer = ConfigWriter(log, { PutResult(true) }, Executor { it.run() }, Executor { mainQueue += it })
        val ctx = PrefsContext(MemoryPrefs())
        val store = SponsorUserIdStore(writer, log, remoteConnected = { true }, readRemote = { remote })

        store.save(ctx, "pending-id") { _, _ -> }
        while (mainQueue.isNotEmpty()) mainQueue.removeAt(0).run()
        assertEquals("pending-id", store.resolve(ctx))

        remote = ""
        assertEquals("pending-id", store.resolve(ctx))
        remote = "pre-save-id"
        assertEquals("pending-id", store.resolve(ctx))

        remote = "imported-module-id"
        assertEquals("imported-module-id", store.resolve(ctx))
        assertEquals("imported-module-id", store.resolve(ctx))
    }

    @Test
    fun conditionalSyncAdoptsTheIdTheModuleAlreadyStored() {
        val log = RecordingLogger()
        val sent = ArrayList<Write>()
        val kept = "imported-from-module-1234"
        val writer = ConfigWriter(
            log,
            { sent += it; PutResult(false, "已有设置", kept) },
            Executor { it.run() },
            Executor { it.run() },
        )
        val prefs = MemoryPrefs()
        val ctx = PrefsContext(prefs)
        val store = SponsorUserIdStore(writer, log, remoteConnected = { true }, readRemote = { "" })

        val generated = store.resolve(ctx)
        assertTrue(generated != kept)
        assertEquals(Write.Text(sponsorAccountSetting.key, generated, onlyIfUnset = true), sent.single())
        assertEquals(kept, store.resolve(ctx))
        assertEquals("must not push the generated id again", 1, sent.size)
        assertEquals(kept, prefs.getString("private_user_id", null))
    }
}
