package io.github.bilienhancer.hook

import android.content.Context
import android.os.Bundle
import androidx.core.net.toUri
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.core.MineSnapshot
import io.github.bilienhancer.core.MineSnapshotCodec

/**
 * Publishes the host's live Mine page to the module app. Consecutive captures that describe the same page
 * (ignoring [MineSnapshot.capturedAt]) are dropped so a refresh does not spam IPC. A capture is compared with the one before
 * it, on its way or delivered, so the page delivered last is always the one captured last.
 */
open class MineSnapshotSender(
    private val log: Logger,
    private val context: () -> Context?,
    private val dispatch: (() -> Unit) -> Unit = { it() },
) {
    private val gate = Any()

    /** The newest capture sent on its way. Null when it failed, so the next capture goes out whatever it shows. */
    private var newest: String? = null

    open fun send(snapshot: MineSnapshot) {
        val payload = try {
            MineSnapshotCodec.encode(snapshot)
        } catch (t: Throwable) {
            log.warn("mine snapshot: could not encode", t)
            return
        }
        val fingerprint = try {
            MineSnapshotCodec.encode(snapshot.copy(capturedAt = 0L))
        } catch (t: Throwable) {
            log.warn("mine snapshot: could not encode", t)
            return
        }
        synchronized(gate) {
            if (fingerprint == newest) return
            newest = fingerprint
        }
        fun failed() = synchronized(gate) {
            if (newest === fingerprint) newest = null
        }
        try {
            dispatch { if (!publish(payload)) failed() }
        } catch (t: Throwable) {
            failed()
            log.warn("mine snapshot: could not reach ${Contract.MODULE_PACKAGE}", t)
        }
    }

    /**
     * Hands [onReady] the snapshot the module app stored, or null when it has none or cannot be reached. The call to the
     * module app runs through [dispatch], and [onReady] runs there too.
     */
    open fun stored(onReady: (MineSnapshot?) -> Unit) {
        try {
            dispatch { onReady(fetchStored()) }
        } catch (t: Throwable) {
            log.warn("mine snapshot: could not reach ${Contract.MODULE_PACKAGE}", t)
            onReady(null)
        }
    }

    private fun fetchStored(): MineSnapshot? =
        try {
            context()?.let(::readStored)?.let(MineSnapshotCodec::decode)
        } catch (t: Throwable) {
            log.warn("mine snapshot: could not read the stored one", t)
            null
        }

    private fun publish(payload: String): Boolean {
        val app = try {
            context()
        } catch (t: Throwable) {
            log.warn("mine snapshot: could not reach ${Contract.MODULE_PACKAGE}", t)
            return false
        }
        if (app == null) {
            log.warn("mine snapshot: the host has no application yet")
            return false
        }
        return try {
            deliver(app, payload)
            true
        } catch (t: Throwable) {
            log.warn("mine snapshot: could not reach ${Contract.MODULE_PACKAGE}", t)
            false
        }
    }

    /** Hands [payload] to the module app's provider. */
    protected open fun deliver(app: Context, payload: String) {
        val extras = Bundle().apply { putString(Contract.EXTRA_MINE_SNAPSHOT, payload) }
        app.contentResolver.call(
            "content://${Contract.REPORT_AUTHORITY}".toUri(),
            Contract.METHOD_PUBLISH_MINE_SNAPSHOT,
            null,
            extras,
        )
    }

    /** The stored snapshot's text from the module app's provider, or null when it has none. */
    protected open fun readStored(app: Context): String? =
        app.contentResolver.call(
            "content://${Contract.REPORT_AUTHORITY}".toUri(),
            Contract.METHOD_READ_MINE_SNAPSHOT,
            null,
            null,
        )?.getString(Contract.EXTRA_MINE_SNAPSHOT)
}
