package io.github.bilienhancer.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.MineSnapshotCodec

class ReportProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = context ?: return null
        return when (method) {
            Contract.METHOD_PUBLISH -> publishReport(app, extras)
            Contract.METHOD_PUBLISH_MINE_SNAPSHOT -> publishMineSnapshot(app, extras)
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
        return null
    }

    private fun fromHost(context: Context): Boolean =
        context.packageManager.getPackagesForUid(Binder.getCallingUid())?.contains(Contract.HOST_PACKAGE) == true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
