package io.github.bilienhancer.app

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.MineIcons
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
    private const val CACHE_ENTRIES = 96

    private val main = Handler(Looper.getMainLooper())
    private val cache = LruCache<String, ImageBitmap>(CACHE_ENTRIES)
    private val versionState = mutableIntStateOf(0)

    val version: Int get() = versionState.intValue

    fun put(context: Context, key: String, bytes: ByteArray) {
        try {
            writeTo(File(context.filesDir, DIR), key, bytes)
        } catch (t: Throwable) {
            Log.w(TAG, "mine icon not stored", t)
            return
        }
        cache.remove(key)
        main.post { versionState.intValue++ }
    }

    /** The icon if it is in memory. */
    fun cached(key: String): ImageBitmap? = cache.get(key)

    /** The icon from memory or disk, null when none was sent for [key]. Reads a file, so keep it off the main thread. */
    fun load(context: Context, key: String): ImageBitmap? {
        cache.get(key)?.let { return it }
        val bytes = readFrom(File(context.filesDir, DIR), key) ?: return null
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() ?: return null
        cache.put(key, bitmap)
        return bitmap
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
