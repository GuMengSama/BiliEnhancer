package io.github.bilienhancer.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.DiagnosticsCodec
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Ids
import io.github.bilienhancer.core.MineIcons
import io.github.bilienhancer.core.MineSnapshotCodec
import io.github.bilienhancer.core.Receipt

class ReportProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let(AppLog::attach)
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = context ?: return null
        return when (method) {
            Contract.METHOD_PUBLISH, Contract.METHOD_PUBLISH_PAST -> publishReport(app, extras, past = method == Contract.METHOD_PUBLISH_PAST)
            Contract.METHOD_PUBLISH_MINE_SNAPSHOT -> publishMineSnapshot(app, extras)
            Contract.METHOD_PUBLISH_MINE_ICON -> publishMineIcon(app, extras)
            Contract.METHOD_READ_MINE_SNAPSHOT -> readMineSnapshot(app)
            Contract.METHOD_READ_MINE_ICON -> readMineIcon(app, extras)
            else -> null
        }
    }

    /** Replies which report it was and what became of it. A report from before there were ids gets a reply without one. */
    private fun publishReport(app: Context, extras: Bundle?, past: Boolean): Bundle? {
        if (!fromHost(app)) {
            AppLog.warn("report refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val diagnostics = try {
            DiagnosticsCodec.decode(extras?.getStringArrayList(Contract.EXTRA_LINES))
        } catch (t: Throwable) {
            AppLog.warn("report refused: unreadable extras", t, EventCode.REPORT_REJECTED)
            null
        }
        if (diagnostics == null) {
            AppLog.warn("report refused: not a bilienhancer report", code = EventCode.REPORT_REJECTED)
            return receipt(idOf(extras), Receipt.REJECTED)
        }
        val id = diagnostics.origin?.report
        if (past) return receipt(id, if (id == null) Receipt.REJECTED else ReportStore.putPast(app, diagnostics))
        val receipt = ReportStore.put(app, diagnostics)
        // An answer to someone who only looks starts no search.
        if (!diagnostics.readOnly) {
            try {
                LocationScan.scanAndStoreBlocking(app, diagnostics)
            } catch (t: Throwable) {
                AppLog.warn("locations: scan failed", t, EventCode.SCAN_FAILED)
            }
        }
        return receipt(id, receipt)
    }

    /** What the sender calls something that cannot be read. */
    private fun idOf(extras: Bundle?): String? = try {
        Ids.parse(extras?.getString(Contract.EXTRA_REPORT_ID))
    } catch (_: Throwable) {
        null
    }

    private fun receipt(id: String?, receipt: Receipt) = Bundle().apply {
        putString(Contract.EXTRA_REPORT_ID, id)
        putString(Contract.EXTRA_OUTCOME, receipt.wire)
    }

    private fun publishMineSnapshot(app: Context, extras: Bundle?): Bundle? {
        if (!fromHost(app)) {
            AppLog.warn("mine snapshot refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val snapshot = try {
            MineSnapshotCodec.decode(extras?.getString(Contract.EXTRA_MINE_SNAPSHOT))
        } catch (t: Throwable) {
            AppLog.warn("mine snapshot refused: unreadable extras", t)
            null
        }
        if (snapshot == null) {
            AppLog.warn("mine snapshot refused: not a valid snapshot")
            return null
        }
        MineSnapshotStore.put(app, snapshot)
        MineIconStore.prune(app, snapshot)
        return null
    }

    private fun readMineSnapshot(app: Context): Bundle? {
        if (!fromHost(app)) {
            AppLog.warn("mine snapshot read refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val snapshot = MineSnapshotStore.read(app) ?: return null
        return Bundle().apply { putString(Contract.EXTRA_MINE_SNAPSHOT, MineSnapshotCodec.encode(snapshot)) }
    }

    private fun readMineIcon(app: Context, extras: Bundle?): Bundle? {
        if (!fromHost(app)) {
            AppLog.warn("mine icon read refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val key = extras?.getString(Contract.EXTRA_MINE_ICON_KEY)?.takeIf { it.isNotEmpty() } ?: return null
        val bytes = MineIconStore.read(app, key) ?: return null
        return Bundle().apply { putByteArray(Contract.EXTRA_MINE_ICON_BYTES, bytes) }
    }

    private fun publishMineIcon(app: Context, extras: Bundle?): Bundle? {
        if (!fromHost(app)) {
            AppLog.warn("mine icon refused: the caller is not ${Contract.HOST_PACKAGE}")
            return null
        }
        val key = extras?.getString(Contract.EXTRA_MINE_ICON_KEY)
        val bytes = extras?.getByteArray(Contract.EXTRA_MINE_ICON_BYTES)
        if (key.isNullOrEmpty() || bytes == null || bytes.isEmpty() || bytes.size > MineIcons.MAX_BYTES || !isImage(bytes)) {
            AppLog.warn("mine icon refused: not a valid icon")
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
