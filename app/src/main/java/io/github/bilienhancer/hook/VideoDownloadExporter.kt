package io.github.bilienhancer.hook

import android.Manifest
import android.annotation.TargetApi
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import io.github.bilienhancer.core.VideoToolsCodec
import io.github.bilienhancer.net.DownloadCancelledException
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Exports muxed MP4 videos and cover images to public storage via Scoped Storage (`MediaStore`) on Android 10+
 * and public directories on Android 9, and reads Bilibili's logged-in account cookie header.
 */
internal object VideoDownloadExporter {
    private const val SUB_DIR = "BiliEnhancer"
    private const val TEMP_PREFIX = ".bilienhancer_"
    private const val TEMP_SUFFIX = ".tmp"
    private const val MARKER_NAME = "in_progress.marker"

    @TargetApi(Build.VERSION_CODES.Q)
    fun muxVideoDirectlyToDownloads(
        context: Context,
        fileName: String,
        cancelled: () -> Boolean,
        muxIntoFd: (FileDescriptor) -> Result<Unit>,
    ): Result<String> = runCatching {
        if (cancelled()) throw DownloadCancelledException()
        savePending(
            context.contentResolver, MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            Environment.DIRECTORY_DOWNLOADS, fileName, "video/mp4", cancelled,
        ) { resolver, uri ->
            val descriptor = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("无法打开下载文件")
            descriptor.use {
                muxIntoFd(it.fileDescriptor).getOrThrow()
                if (it.statSize == 0L) throw IOException("混流输出的 MP4 文件为空")
            }
        }
    }

    @TargetApi(Build.VERSION_CODES.Q)
    private fun savePending(
        resolver: ContentResolver,
        collection: Uri,
        directory: String,
        fileName: String,
        mime: String,
        cancelled: () -> Boolean,
        write: (ContentResolver, Uri) -> Unit,
    ): String {
        val relativePath = "$directory/$SUB_DIR"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("无法写入 $relativePath")
        try {
            write(resolver, uri)
            if (cancelled()) throw DownloadCancelledException()
            val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, publish, null, null) <= 0) throw IOException("无法发布文件到 $relativePath")
        } catch (error: Throwable) {
            try {
                resolver.delete(uri, null, null)
            } catch (cleanup: Throwable) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
        val actualName = runCatching {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        return "$relativePath/${actualName ?: fileName}"
    }

    fun checkLegacyStorageAccess(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun exportVideoToDownloads(
        context: Context,
        sourceMp4: File,
        fileName: String,
        cancelled: () -> Boolean,
    ): Result<String> = runCatching {
        if (sourceMp4.length() <= 0L) throw IOException("源视频文件不存在")
        saveLegacy(context, Environment.DIRECTORY_DOWNLOADS, fileName, "video/mp4") { dest ->
            FileInputStream(sourceMp4).use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        if (cancelled()) throw DownloadCancelledException()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (cancelled()) throw DownloadCancelledException()
        }
    }

    fun exportCoverToPictures(context: Context, bytes: ByteArray, bvid: String, extension: String): Result<String> = runCatching {
        val fileName = "$bvid.$extension"
        val mime = VideoToolsCodec.coverMime(extension)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            savePending(
                context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                Environment.DIRECTORY_PICTURES, fileName, mime, { false },
            ) { resolver, uri ->
                (resolver.openOutputStream(uri) ?: throw IOException("无法打开输出流")).use { it.write(bytes) }
            }
        } else {
            saveLegacy(context, Environment.DIRECTORY_PICTURES, fileName, mime) { it.writeBytes(bytes) }
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(context: Context, directory: String, fileName: String, mime: String, write: (File) -> Unit): String {
        val public = checkLegacyStorageAccess(context)
        val base = if (public) {
            Environment.getExternalStoragePublicDirectory(directory)
        } else {
            context.getExternalFilesDir(directory) ?: throw IOException("应用外部存储不可用")
        }
        val dir = File(base, SUB_DIR)
        val dest = writeToDirAtomically(dir, fileName, write)
        if (public) MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
        return dest.absolutePath
    }

    /** Writes into a hidden temporary file in [dir] and renames it to a unique final name once complete. */
    internal fun writeToDirAtomically(dir: File, fileName: String, write: (File) -> Unit): File {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建导出目录")
        val temp = File.createTempFile(TEMP_PREFIX, TEMP_SUFFIX, dir)
        try {
            write(temp)
            val dest = uniqueFile(dir, fileName)
            if (!temp.renameTo(dest)) throw IOException("无法重命名导出文件")
            return dest
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    /** Records an active download in [tempDir] so a process kill can be detected and cleaned up on next open. */
    internal fun markDownloadStarted(tempDir: File, label: String) {
        if (!tempDir.isDirectory && !tempDir.mkdirs()) throw IOException("无法创建下载缓存目录")
        clearDownloadTemp(tempDir)
        File(tempDir, MARKER_NAME).writeText(label.trim(), Charsets.UTF_8)
    }

    /** Removes all temporary download files and any in-progress marker in [tempDir]. */
    internal fun clearDownloadTemp(tempDir: File) {
        tempDir.listFiles()?.filter { it.isFile }?.forEach { file ->
            try {
                file.delete()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * If a prior download left a marker in [tempDir] (because the process was killed before cleanup), deletes all
     * leftover files in [tempDir] and returns a user-facing notice. Returns null when no download was interrupted.
     */
    internal fun consumeInterruptedDownload(tempDir: File): String? {
        val marker = File(tempDir, MARKER_NAME)
        if (!marker.isFile) return null
        val label = runCatching { marker.readText(Charsets.UTF_8).trim() }.getOrDefault("")
        clearDownloadTemp(tempDir)
        return if (label.isNotEmpty()) {
            "上次下载（$label）因应用被关闭或回收而中断，已清理临时文件"
        } else {
            "上次下载因应用被关闭或回收而中断，已清理临时文件"
        }
    }

    /** Cleans hidden `.bilienhancer_*.tmp` files left in [dir] after an interrupted legacy export. */
    internal fun cleanStaleTempFiles(dir: File) {
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith(TEMP_PREFIX) && file.name.endsWith(TEMP_SUFFIX)) {
                try {
                    file.delete()
                } catch (_: Throwable) {
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun cleanLegacyTempFiles(context: Context) {
        runCatching {
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { cleanStaleTempFiles(File(it, SUB_DIR)) }
            if (checkLegacyStorageAccess(context)) {
                cleanStaleTempFiles(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_DIR))
            }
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
