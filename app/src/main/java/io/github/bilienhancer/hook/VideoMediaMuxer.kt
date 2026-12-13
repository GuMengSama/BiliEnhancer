package io.github.bilienhancer.hook

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.net.DownloadCancelledException
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Muxes separate DASH video (`.m4s`) and optional audio (`.m4s`) tracks into a standard MP4 file using Android's
 * native [MediaExtractor] and [MediaMuxer].
 */
internal object VideoMediaMuxer {
    private const val INITIAL_VIDEO_BUFFER_BYTES = 4 * 1024 * 1024
    private const val INITIAL_AUDIO_BUFFER_BYTES = 512 * 1024
    private const val MAX_BUFFER_BYTES = 16 * 1024 * 1024

    fun mux(
        videoFile: File,
        audioFile: File?,
        outFile: File,
        expectAudio: Boolean,
        cancelled: () -> Boolean,
        log: Logger,
    ): Result<File> = muxTracks(videoFile, audioFile, expectAudio, cancelled, log) {
        outFile.parentFile?.mkdirs()
        MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }.mapCatching {
        if (outFile.length() <= 0L) throw IOException("混流输出的 MP4 文件为空")
        outFile
    }.onFailure { quietly { outFile.delete() } }

    fun muxToFd(
        videoFile: File,
        audioFile: File?,
        outFd: FileDescriptor,
        expectAudio: Boolean,
        cancelled: () -> Boolean,
        log: Logger,
    ): Result<Unit> = muxTracks(videoFile, audioFile, expectAudio, cancelled, log) {
        MediaMuxer(outFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun muxTracks(
        videoFile: File,
        audioFile: File?,
        expectAudio: Boolean,
        cancelled: () -> Boolean,
        log: Logger,
        createMuxer: () -> MediaMuxer,
    ): Result<Unit> = runCatching {
        if (cancelled()) throw DownloadCancelledException()
        if (videoFile.length() <= 0L) throw IOException("视频临时文件缺失")
        val videoExtractor = MediaExtractor()
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            val videoTrack = selectFirstTrack(videoExtractor, "video/")
                ?: throw IOException("未在视频流中找到视频轨道")
            if (videoExtractor.sampleTrackIndex < 0) throw IOException("视频轨道为空")
            val videoFormat = videoExtractor.getTrackFormat(videoTrack)
            val audioFormat = if (audioFile != null && audioFile.length() > 0L) {
                val extractor = MediaExtractor()
                audioExtractor = extractor
                try {
                    extractor.setDataSource(audioFile.absolutePath)
                    selectFirstTrack(extractor, "audio/")?.takeIf { extractor.sampleTrackIndex >= 0 }
                        ?.let(extractor::getTrackFormat)
                } catch (error: Exception) {
                    throw IOException("无法读取音频轨道，音频损坏或编码不兼容", error)
                }
            } else {
                null
            }
            if (expectAudio && audioFormat == null) throw IOException("未找到可用的音频轨道，无法合成带声音的视频")
            val firstVideoPts = videoExtractor.sampleTime
            val firstAudioPts = if (audioFormat != null) audioExtractor!!.sampleTime else Long.MAX_VALUE
            val minPts = minOf(firstVideoPts, firstAudioPts)
            val ptsOffset = if (minPts < 0L) Math.negateExact(minPts) else 0L

            muxer = createMuxer()
            val video = Track(videoExtractor, addTrack(muxer, videoFormat), videoFormat, INITIAL_VIDEO_BUFFER_BYTES)
            val audio = audioFormat?.let {
                Track(audioExtractor!!, addTrack(muxer, it), it, INITIAL_AUDIO_BUFFER_BYTES)
            }
            try {
                muxer.start()
            } catch (error: RuntimeException) {
                throw IOException("无法启动 MP4 混流，设备可能不兼容此音视频编码，请尝试其他画质或编码", error)
            }
            started = true
            while (!video.finished || audio?.finished == false) {
                if (cancelled()) throw DownloadCancelledException()
                val next = if (audio != null && !audio.finished && (video.finished || audio.pts < video.pts)) audio else video
                next.writeNext(muxer, ptsOffset)
            }
            if (!video.written) throw IOException("视频轨道为空")
            if (expectAudio && audio?.written != true) throw IOException("音频轨道没有可用的音频样本")
            muxer.stop()
            started = false
            muxer.release()
            muxer = null
        } finally {
            quietly { videoExtractor.release() }
            quietly { audioExtractor?.release() }
            muxer?.let { output ->
                if (started) quietly { output.stop() }
                quietly { output.release() }
            }
        }
    }.onFailure { if (it !is DownloadCancelledException) log.warn("video tools: mux failed", it) }

    private fun addTrack(muxer: MediaMuxer, format: MediaFormat): Int = try {
        muxer.addTrack(format)
    } catch (error: RuntimeException) {
        val mime = format.getString(MediaFormat.KEY_MIME)
        throw IOException("设备不兼容此 MP4 轨道编码（$mime），请尝试其他画质或编码", error)
    }

    private class Track(
        private val extractor: MediaExtractor,
        private val index: Int,
        format: MediaFormat,
        initialSize: Int,
    ) {
        private var buffer = allocateBuffer(format, initialSize)
        private val info = MediaCodec.BufferInfo()
        private val isAudio = format.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        val pts: Long get() = extractor.sampleTime
        var finished = false
            private set
        var written = false
            private set

        fun writeNext(muxer: MediaMuxer, ptsOffset: Long) {
            val read = readSampleGrowable(extractor, buffer)
            buffer = read.buffer
            if (read.size < 0) {
                finished = true
                return
            }
            val flags = extractor.sampleFlags
            if (flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) throw IOException("音视频流受 DRM 加密保护，无法混流")
            val shiftedPts = Math.addExact(pts, ptsOffset)
            if (read.size > 0 && (!isAudio || !written || shiftedPts >= info.presentationTimeUs)) {
                val keyFrame = flags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, read.size, shiftedPts, if (keyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(index, buffer, info)
                written = true
            }
            finished = !extractor.advance()
        }
    }

    private inline fun quietly(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
        }
    }

    private fun selectFirstTrack(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) {
                extractor.selectTrack(i)
                return i
            }
        }
        return null
    }

    private fun allocateBuffer(format: MediaFormat, minBytes: Int): ByteBuffer {
        val reported = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            runCatching { format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
        } else {
            0
        }
        val size = maxOf(minBytes, reported).coerceAtMost(MAX_BUFFER_BYTES)
        return ByteBuffer.allocateDirect(size)
    }

    private class SampleRead(val size: Int, val buffer: ByteBuffer)

    private fun readSampleGrowable(extractor: MediaExtractor, initial: ByteBuffer): SampleRead {
        var buf = initial
        while (true) {
            buf.clear()
            try {
                val n = extractor.readSampleData(buf, 0)
                return SampleRead(n, buf)
            } catch (e: IllegalArgumentException) {
                if (buf.capacity() >= MAX_BUFFER_BYTES) throw e
                val nextSize = (buf.capacity() * 2).coerceAtMost(MAX_BUFFER_BYTES)
                buf = ByteBuffer.allocateDirect(nextSize)
            }
        }
    }
}
