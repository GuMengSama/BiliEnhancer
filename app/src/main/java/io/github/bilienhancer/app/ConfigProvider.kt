package io.github.bilienhancer.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import androidx.annotation.WorkerThread
import io.github.bilienhancer.core.ConfigImport
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.EventCode
import io.github.bilienhancer.core.Feature
import io.github.bilienhancer.core.Features
import io.github.bilienhancer.core.Ids
import io.github.bilienhancer.core.PutResult
import io.github.bilienhancer.core.Write

/**
 * Saves settings for the host, which reads the remote preferences and cannot write them. The host asks with
 * `call(METHOD_PUT, key, extras)`, the new value in [Contract.EXTRA_VALUE], and gets [Contract.EXTRA_SAVED] back.
 */
class ConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        context?.let(AppLog::attach)
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != Contract.METHOD_PUT) return null
        val app = context ?: return null
        val result = when {
            !fromHost(app) -> PutResult(false, "调用方不是哔哩哔哩")
            arg == null -> PutResult(false, "缺少设置项")
            else -> {
                @Suppress("DEPRECATION")
                val value = extras?.get(Contract.EXTRA_VALUE)
                val onlyIfUnset = extras?.getBoolean(Contract.EXTRA_IF_EMPTY) == true
                put(Features.all, arg, value, onlyIfUnset) { ConfigChannel.awaitPrefs(app, FRAMEWORK_WAIT_MS) }
            }
        }
        if (!result.saved) AppLog.warn("put $arg refused: ${result.reason}", code = EventCode.CONFIG_NOT_SAVED)
        return Bundle().apply {
            putBoolean(Contract.EXTRA_SAVED, result.saved)
            putString(Contract.EXTRA_REASON, result.reason)
            result.kept?.let { putString(Contract.EXTRA_KEPT, it) }
        }
    }

    private fun fromHost(context: Context): Boolean =
        context.packageManager.getPackagesForUid(Binder.getCallingUid())?.contains(Contract.HOST_PACKAGE) == true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private companion object {
        const val FRAMEWORK_WAIT_MS = 5000L
    }
}

/**
 * Held by every write, so a generated id and an import cannot pass each other and a refused write takes back only its own
 * change. Never held across the framework wait.
 */
private val configWriteLock = Any()

/**
 * Commits [change] and says whether the framework took it. The remote preferences change their local copy before they ask
 * the framework, so a refused change is taken back there.
 */
@WorkerThread
internal fun SharedPreferences.save(change: SharedPreferences.Editor.() -> Unit): PutResult = synchronized(configWriteLock) {
    val before = all
    val reason = try {
        if (edit().apply(change).commit()) return PutResult(true)
        "框架拒绝写入"
    } catch (t: Throwable) {
        t.message ?: t.javaClass.simpleName
    }
    try {
        val now = all
        edit().apply { for (key in before.keys + now.keys) if (before[key] != now[key]) putRaw(key, before[key]) }.commit()
    } catch (t: Throwable) {
        AppLog.warn("refused change not taken back", t)
    }
    PutResult(false, reason)
}

private fun SharedPreferences.Editor.putRaw(key: String, value: Any?) {
    when (value) {
        null -> remove(key)
        is Boolean -> putBoolean(key, value)
        is Int -> putInt(key, value)
        is String -> putString(key, value)
        is Set<*> -> putStringSet(key, value.filterIsInstanceTo(HashSet()))
    }
}

/** Shown when a conditional put finds a value already stored. [PutResult.kept] carries that value. */
internal const val ALREADY_SET_REASON = "已有设置"

/** Stores [write], and with it the mark by which the host's next report shows that it has read this save. */
internal fun SharedPreferences.Editor.put(write: Write) {
    putString(Contract.KEY_CONFIG_REVISION, Ids.next())
    putValue(write)
}

private fun SharedPreferences.Editor.putValue(write: Write) {
    when (write) {
        is Write.Flag -> putBoolean(write.key, write.on)
        is Write.Number -> putInt(write.key, write.value)
        is Write.Text -> putString(write.key, write.text)
    }
}

/** Stores every entry of [import], clearing the ones it resets. */
internal fun SharedPreferences.Editor.put(import: ConfigImport) {
    putString(Contract.KEY_CONFIG_REVISION, Ids.next())
    for ((key, write) in import.entries) if (write == null) remove(key) else putValue(write)
}

/** Saves [value] under [key] when [Write.parse] accepts it. [prefs] is asked for only then, and null means no framework link. */
internal fun put(
    features: List<Feature>,
    key: String,
    value: Any?,
    onlyIfUnset: Boolean = false,
    prefs: () -> SharedPreferences?,
): PutResult {
    val write = Write.parse(features, key, value) ?: return PutResult(false, "未知设置或值无效")
    val target = prefs() ?: return PutResult(false, "框架未连接")
    return try {
        synchronized(configWriteLock) {
            if (onlyIfUnset && write is Write.Text) {
                val existing = target.getString(write.key, null)
                if (!existing.isNullOrBlank()) return@synchronized PutResult(false, ALREADY_SET_REASON, existing)
            }
            target.save { put(write) }
        }
    } catch (t: Throwable) {
        PutResult(false, t.message ?: t.javaClass.simpleName)
    }
}
