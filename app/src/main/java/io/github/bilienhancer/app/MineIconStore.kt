package io.github.bilienhancer.app

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.MineIcons
import io.github.bilienhancer.core.MineSnapshot
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon

/**
 * The Mine-page icons the host sent, one file per [MineIcons] key under `files/mine_icons`. [version] changes after
 * every stored icon, so a composable that reads it draws again.
 */
object MineIconStore {
    private const val TAG = Contract.LOG_TAG
    private const val DIR = "mine_icons"
    private const val CACHE_BYTES = 8 * 1024 * 1024
    private val STORED_NAME = Regex("[0-9a-f]{64}")

    private val main = Handler(Looper.getMainLooper())
    private val cache = IconCache<ImageBitmap>(CACHE_BYTES) { it.asAndroidBitmap().byteCount }
    private val versionState = mutableIntStateOf(0)

    val version: Int get() = versionState.intValue

    fun put(context: Context, key: String, bytes: ByteArray) {
        try {
            writeTo(File(context.filesDir, DIR), key, bytes)
        } catch (t: Throwable) {
            Log.w(TAG, "mine icon not stored", t)
            return
        }
        // After the write, not before: a load that read the old file before it was replaced must fail its generation check.
        cache.invalidate(key)
        main.post { versionState.intValue++ }
    }

    /**
     * Deletes the icon files a stored live [snapshot] no longer draws. Runs on the caller's thread, which is the
     * provider's binder thread, never the main thread.
     */
    fun prune(context: Context, snapshot: MineSnapshot) {
        try {
            pruneTo(File(context.filesDir, DIR), snapshot)
        } catch (t: Throwable) {
            Log.w(TAG, "mine icons not pruned", t)
        }
    }

    /** The stored bytes of [key], null when none was sent. Reads a file, so keep it off the main thread. */
    fun read(context: Context, key: String): ByteArray? = readFrom(File(context.filesDir, DIR), key)

    /** The icon if it is in memory. */
    fun cached(key: String): ImageBitmap? = cache.get(key)

    /** The icon from memory or disk, null when none was sent for [key]. Reads a file, so keep it off the main thread. */
    fun load(context: Context, key: String): ImageBitmap? {
        cache.get(key)?.let { return it }
        val generation = cache.generation(key)
        val bytes = readFrom(File(context.filesDir, DIR), key) ?: return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() ?: return null
        cache.putIfCurrent(key, generation, bitmap)
        return bitmap
    }

    /** Deletes the icon files of keys [snapshot] does not draw. A built-in layout prunes nothing. Unfinished writes and foreign files stay. */
    internal fun pruneTo(dir: File, snapshot: MineSnapshot) {
        if (!snapshot.isLive) return
        val keep = MineIcons.keysOf(snapshot).mapTo(HashSet()) { MineIcons.fileName(it) }
        for (file in dir.listFiles().orEmpty()) {
            if (file.isFile && STORED_NAME.matches(file.name) && file.name !in keep) file.delete()
        }
    }

    internal fun readFrom(dir: File, key: String): ByteArray? =
        try {
            File(dir, MineIcons.fileName(key)).takeIf { it.isFile }?.readBytes()
        } catch (t: Throwable) {
            Log.w(TAG, "stored mine icon unreadable", t)
            null
        }

    internal fun writeTo(dir: File, key: String, bytes: ByteArray) {
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, MineIcons.fileName(key))
        val tmp = File(dir, "${file.name}.tmp")
        tmp.writeBytes(bytes)
        check(tmp.renameTo(file)) { "cannot replace $file" }
    }
}

/**
 * The icon the host sent for [key], else [fallback] at [fallbackSize]. A stored icon keeps its own colors, the fallback
 * takes [tint]. A [pictureTint] repaints the stored icon in that one color instead, for the single-color line icons of the
 * top bar, which the host drew in its own theme.
 */
@Composable
fun HostIcon(
    key: String,
    size: Dp,
    fallback: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    fallbackSize: Dp = size,
    pictureTint: Color? = null,
) {
    val context = LocalContext.current.applicationContext
    val version = MineIconStore.version
    val bitmap by produceState(initialValue = MineIconStore.cached(key), key, version) {
        value = if (key.isEmpty()) null else withContext(Dispatchers.IO) { MineIconStore.load(context, key) }
    }
    val shown = bitmap
    if (shown != null) {
        Image(
            shown,
            contentDescription = null,
            modifier.size(size),
            contentScale = ContentScale.Fit,
            colorFilter = pictureTint?.let { ColorFilter.tint(it) },
        )
    } else {
        Icon(fallback, contentDescription = null, modifier.size(fallbackSize), tint = tint)
    }
}
