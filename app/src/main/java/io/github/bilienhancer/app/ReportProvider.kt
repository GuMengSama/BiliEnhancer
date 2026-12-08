package io.github.bilienhancer.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.MineIcons
import io.github.bilienhancer.core.MineSnapshotCodec

class ReportProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = context ?: return null
        return when (method) {
            Contract.METHOD_PUBLISH -> publishReport(app, extras)
            Contract.METHOD_PUBLISH_MINE_SNAPSHOT -> publishMineSnapshot(app, extras)
            Contract.METHOD_PUBLISH_MINE_ICON -> publishMineIcon(app, extras)
            Contract.METHOD_READ_MINE_SNAPSHOT -> readMineSnapshot(app)
            Contract.METHOD_READ_MINE_ICON -> readMineIcon(app, extras)
            else -> null
        }
    }

    private fun publishReport(app: Context, extras: Bundle?): Bundle? {
        if (!fromHost(app)) {
            Log.w(Contract.LOG_TAG, "report refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val diagnostics = try {
            DiagnosticsCodec.decode(extras?.getStringArrayList(Contract.EXTRA_LINES))
        } catch (t: Throwable) {
            Log.w(Contract.LOG_TAG, "report refused: unreadable extras", t)
            null
        }
        if (diagnostics == null) {
            Log.w(Contract.LOG_TAG, "report refused: not a bilienhancer report")
            return null
        }
        ReportStore.put(app, diagnostics)
        try {
            LocationScan.scanAndStoreBlocking(app, diagnostics)
        } catch (t: Throwable) {
            Log.w(Contract.LOG_TAG, "locations: scan failed", t)
        }
        return null
    }

    private fun publishMineSnapshot(app: Context, extras: Bundle?): Bundle? {
        if (!fromHost(app)) {
            Log.w(Contract.LOG_TAG, "mine snapshot refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val snapshot = try {
            MineSnapshotCodec.decode(extras?.getString(Contract.EXTRA_MINE_SNAPSHOT))
        } catch (t: Throwable) {
            Log.w(Contract.LOG_TAG, "mine snapshot refused: unreadable extras", t)
            null
        }
        if (snapshot == null) {
            Log.w(Contract.LOG_TAG, "mine snapshot refused: not a valid snapshot")
            return null
        }
        MineSnapshotStore.put(app, snapshot)
        MineIconStore.prune(app, snapshot)
        return null
    }

    private fun readMineSnapshot(app: Context): Bundle? {
        if (!fromHost(app)) {
            Log.w(Contract.LOG_TAG, "mine snapshot read refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val snapshot = MineSnapshotStore.read(app) ?: return null
        return Bundle().apply { putString(Contract.EXTRA_MINE_SNAPSHOT, MineSnapshotCodec.encode(snapshot)) }
    }

    private fun readMineIcon(app: Context, extras: Bundle?): Bundle? {
        if (!fromHost(app)) {
            Log.w(Contract.LOG_TAG, "mine icon read refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val key = extras?.getString(Contract.EXTRA_MINE_ICON_KEY)?.takeIf { it.isNotEmpty() } ?: return null
        val bytes = MineIconStore.read(app, key) ?: return null
        return Bundle().apply { putByteArray(Contract.EXTRA_MINE_ICON_BYTES, bytes) }
    }

    private fun publishMineIcon(app: Context, extras: Bundle?): Bundle? {
        if (!fromHost(app)) {
            Log.w(Contract.LOG_TAG, "mine icon refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val key = extras?.getString(Contract.EXTRA_MINE_ICON_KEY)
        val bytes = extras?.getByteArray(Contract.EXTRA_MINE_ICON_BYTES)
        if (key.isNullOrEmpty() || bytes == null || bytes.isEmpty() || bytes.size > MineIcons.MAX_BYTES || !isImage(bytes)) {
            Log.w(Contract.LOG_TAG, "mine icon refused: not a valid icon")
            return null
        }
        MineIconStore.put(app, key, bytes)
        return null
    }

    /** True when [bytes] decode to a picture no larger than [MAX_ICON_SIDE] on a side. Reads the header only. */
    private fun isImage(bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth in 1..MAX_ICON_SIDE && bounds.outHeight in 1..MAX_ICON_SIDE
    }

    private fun fromHost(context: Context): Boolean =
        context.packageManager.getPackagesForUid(Binder.getCallingUid())?.contains(Contract.HOST_PACKAGE) == true

    private companion object {
        const val MAX_ICON_SIDE = 1024
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
