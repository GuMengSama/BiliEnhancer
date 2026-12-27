package io.github.bilienhancer.hook

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import io.github.bilienhancer.core.CoverFormat
import io.github.bilienhancer.net.DownloadCancelledException
import java.io.File
import java.io.FileDescriptor
import java.io.IOException

/**
 * Exports muxed MP4 videos and cover images to public storage via Scoped Storage (`MediaStore`), and reads Bilibili's logged-in account cookie header.
 */
internal object VideoDownloadExporter {
    private const val SUB_DIR = "BiliEnhancer"
    private const val MARKER_NAME = "in_progress.marker"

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

    fun exportCoverToPictures(context: Context, bytes: ByteArray, bvid: String, format: CoverFormat): Result<String> = runCatching {
        val fileName = "$bvid.${format.extension}"
        savePending(
            context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            Environment.DIRECTORY_PICTURES, fileName, format.mime, { false },
        ) { resolver, uri ->
            (resolver.openOutputStream(uri) ?: throw IOException("无法打开输出流")).use { it.write(bytes) }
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
            "上次下载（$label）因应用被关闭或回收而中断，已清理下载缓存"
        } else {
            "上次下载因应用被关闭或回收而中断，已清理下载缓存"
        }
    }
}
