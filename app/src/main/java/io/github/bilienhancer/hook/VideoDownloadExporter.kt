package io.github.bilienhancer.hook

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import io.github.bilienhancer.core.VideoToolsCodec
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Exports muxed MP4 videos and cover images to public storage via Scoped Storage (`MediaStore`) on Android 10+
 * and public directories on Android 9, and reads Bilibili's logged-in account cookie header.
 */
internal object VideoDownloadExporter {
    private const val SUB_DIR = "BiliEnhancer"

    /** Saves [sourceMp4] into `Download/BiliEnhancer/[fileName]` and returns the display path. */
    fun exportVideoToDownloads(context: Context, sourceMp4: File, fileName: String): Result<String> = runCatching {
        if (!sourceMp4.exists() || sourceMp4.length() <= 0L) throw IOException("源视频文件不存在")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SUB_DIR")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法写入系统下载目录")
            try {
                val out = resolver.openOutputStream(uri) ?: throw IOException("无法打开输出流")
                out.buffered(128 * 1024).use { output ->
                    FileInputStream(sourceMp4).buffered(128 * 1024).use { input ->
                        input.copyTo(output, bufferSize = 128 * 1024)
                    }
                    output.flush()
                }
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
            } catch (t: Throwable) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Throwable) {
                }
                throw t
            }
            "${Environment.DIRECTORY_DOWNLOADS}/$SUB_DIR/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_DIR)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建目录 ${dir.absolutePath}")
            val dest = uniqueFile(dir, fileName)
            FileInputStream(sourceMp4).buffered(128 * 1024).use { input ->
                FileOutputStream(dest).buffered(128 * 1024).use { output ->
                    input.copyTo(output, bufferSize = 128 * 1024)
                    output.flush()
                }
            }
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("video/mp4"), null)
            "${Environment.DIRECTORY_DOWNLOADS}/$SUB_DIR/${dest.name}"
        }
    }

    /** Saves cover [bytes] into `Pictures/BiliEnhancer/[bvid].[extension]` and returns the display path. */
    fun exportCoverToPictures(context: Context, bytes: ByteArray, bvid: String, extension: String): Result<String> = runCatching {
        val fileName = "$bvid.$extension"
        val mime = VideoToolsCodec.coverMime(extension)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$SUB_DIR")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法写入相册")
            try {
                (resolver.openOutputStream(uri) ?: throw IOException("无法打开输出流")).use { it.write(bytes) }
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
            } catch (t: Throwable) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Throwable) {
                }
                throw t
            }
            "${Environment.DIRECTORY_PICTURES}/$SUB_DIR/$fileName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), SUB_DIR)
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建目录 ${dir.absolutePath}")
            val dest = uniqueFile(dir, fileName)
            dest.writeBytes(bytes)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
            "${Environment.DIRECTORY_PICTURES}/$SUB_DIR/${dest.name}"
        }
    }

    /** Reads the host Bilibili account's web Cookie header (`SESSDATA=...; bili_jct=...`), or empty if logged out. */
    fun readHostCookies(context: Context): String = runCatching {
        val accountsClass = context.classLoader.loadClass("com.bilibili.lib.accounts.BiliAccounts")
        val accounts = accountsClass.getMethod("get", Context::class.java).invoke(null, context) ?: return@runCatching ""
        val cookieInfo = accountsClass.getMethod("getAccountCookie").invoke(accounts) ?: return@runCatching ""
        val cookies = cookieInfo.javaClass.getField("cookies").get(cookieInfo) as? List<*> ?: return@runCatching ""
        val pairs = LinkedHashMap<String, String>()
        for (bean in cookies) {
            if (bean == null) continue
            val name = bean.javaClass.getField("name").get(bean)?.toString()?.trim()
            val value = bean.javaClass.getField("value").get(bean)?.toString()?.trim()
            if (!name.isNullOrBlank() && !value.isNullOrBlank()) {
                pairs[name] = value
            }
        }
        pairs.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }.getOrDefault("")

    private fun uniqueFile(dir: File, fileName: String): File {
        val base = File(dir, fileName)
        if (!base.exists()) return base
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        for (i in 1..99) {
            val candidate = File(dir, "${stem}_$i$ext")
            if (!candidate.exists()) return candidate
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}$ext")
    }
}
