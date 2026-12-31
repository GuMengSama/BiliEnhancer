package io.github.bilienhancer.hook

import android.content.Context
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.PrivateId
import io.github.bilienhancer.core.SponsorApi
import io.github.bilienhancer.core.SponsorSkip
import io.github.bilienhancer.core.Write
import io.github.bilienhancer.core.sponsorAccountSetting
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Resolves and persists the SponsorBlock private user ID inside the Bilibili host process.
 *
 * - Keeps a pending id so a just-saved ID is not reverted by the pre-save remote snapshot, but drops it as soon as
 *   the remote value changes to a different non-empty id (a newer import wins immediately).
 * - Pushes a locally generated ID only when remote preferences are confirmed connected and empty, and only with
 *   [Write.Text.onlyIfUnset] so an id imported in the module app is preserved and returned.
 * - Caches the local SharedPreferences value in memory to avoid repeated main-thread disk reads.
 */
internal class SponsorUserIdStore(
    private val writer: ConfigWriter,
    private val log: Logger,
    private val remoteConnected: () -> Boolean = { true },
    private val readRemote: () -> String = { SponsorSkip.privateUserId },
) {
    private class Pending(val id: String, val baseline: String)

    @Volatile private var pending: Pending? = null
    @Volatile private var localCache: String? = null
    private val syncedLocalOnce = AtomicBoolean(false)

    fun resolve(context: Context): String = find(context).also(PrivateId::remember)

    private fun find(context: Context): String {
        val remote = readRemote().trim()
        val held = pending
        if (held != null) {
            val caughtUp = remote == held.id
            val superseded = remote.isNotEmpty() && remote != held.baseline && remote != held.id
            if (!caughtUp && !superseded) return held.id
            if (pending === held) pending = null
        }
        if (remote.isNotEmpty()) {
            writeLocal(context, remote)
            return remote
        }
        val local = readLocal(context)
        if (local.isNotEmpty()) {
            if (remoteConnected() && syncedLocalOnce.compareAndSet(false, true)) {
                syncToModule(context, local)
            }
            return local
        }
        val generated = PrivateId.random()
        writeLocal(context, generated)
        if (remoteConnected() && syncedLocalOnce.compareAndSet(false, true)) {
            syncToModule(context, generated)
        }
        return generated
    }

    fun save(context: Context, newId: String, onDone: (Boolean, String?) -> Unit = { _, _ -> }) {
        val trimmed = newId.trim()
        val next = Pending(trimmed, readRemote().trim())
        pending = next
        writer.send(Write.Text(sponsorAccountSetting.key, trimmed)) { result ->
            if (result.saved) {
                writeLocal(context, trimmed)
            } else if (pending === next) {
                pending = null
                log.warn("sponsor: failed to sync private user id: ${SponsorApi.redact(result.reason.orEmpty(), trimmed)}")
            }
            if (!result.saved) writer.cancelAwaited()
            onDone(result.saved, result.reason)
        }
    }

    private fun readLocal(context: Context): String {
        localCache?.let { return it }
        val loaded = try {
            context.applicationContext
                .getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PRIVATE_ID, null)
                ?.trim()
                .orEmpty()
        } catch (_: Throwable) {
            ""
        }
        localCache = loaded
        return loaded
    }

    private fun writeLocal(context: Context, id: String) {
        if (localCache == id) return
        localCache = id
        try {
            val prefs = context.applicationContext.getSharedPreferences(LOCAL_PREFS, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_PRIVATE_ID, null) != id) {
                prefs.edit().putString(KEY_PRIVATE_ID, id).apply()
            }
        } catch (_: Throwable) {
        }
    }

    private fun syncToModule(context: Context, id: String) {
        writer.send(Write.Text(sponsorAccountSetting.key, id, onlyIfUnset = true)) { result ->
            if (result.saved) return@send
            val kept = result.kept?.trim().orEmpty()
            if (kept.isNotEmpty()) {
                if (kept != id) writeLocal(context, kept)
            } else {
                syncedLocalOnce.set(false)
            }
            log.info("sponsor: private id kept locally (${SponsorApi.redact(result.reason.orEmpty(), id)})")
        }
    }

    private companion object {
        const val LOCAL_PREFS = "bilienhancer_sponsor"
        const val KEY_PRIVATE_ID = "private_user_id"
    }
}
