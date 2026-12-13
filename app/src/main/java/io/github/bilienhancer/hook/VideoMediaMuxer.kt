package io.github.bilienhancer.hook

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import io.github.bilienhancer.core.Logger
import io.github.bilienhancer.net.DownloadCancelledException
import java.io.File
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
        cancelled: () -> Boolean,
        log: Logger,
    ): Result<File> {
        if (!videoFile.exists() || videoFile.length() <= 0L) {
            return Result.failure(IOException("视频临时文件缺失"))
        }
        val hasAudio = audioFile != null && audioFile.exists() && audioFile.length() > 0L

        var videoExtractor: MediaExtractor? = null
        var audioExtractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false

        return try {
            videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
            val videoTrack = selectFirstTrack(videoExtractor, "video/")
                ?: throw IOException("未在视频流中找到视频轨道")
            val videoFormat = videoExtractor.getTrackFormat(videoTrack)

            var audioFormat: MediaFormat? = null
            if (hasAudio) {
                audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
                val audioTrack = selectFirstTrack(audioExtractor, "audio/")
                if (audioTrack != null) {
                    audioFormat = audioExtractor.getTrackFormat(audioTrack)
                }
            }

            if (outFile.exists()) outFile.delete()
            outFile.parentFile?.mkdirs()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = audioFormat?.let { muxer.addTrack(it) } ?: -1
            muxer.start()
            started = true

            var videoBuf = allocateBuffer(videoFormat, INITIAL_VIDEO_BUFFER_BYTES)
            var audioBuf = audioFormat?.let { allocateBuffer(it, INITIAL_AUDIO_BUFFER_BYTES) }
            val videoInfo = MediaCodec.BufferInfo()
            val audioInfo = MediaCodec.BufferInfo()

            var videoEos = false
            var audioEos = outAudioTrack < 0
            var lastAudioPts = -1L

            while (!videoEos || !audioEos) {
                if (cancelled()) throw DownloadCancelledException()

                val videoPts = if (!videoEos) videoExtractor.sampleTime else Long.MAX_VALUE
                val audioPts = if (!audioEos) audioExtractor!!.sampleTime else Long.MAX_VALUE

                if (!videoEos && (audioEos || videoPts <= audioPts)) {
                    val read = readSampleGrowable(videoExtractor, videoBuf)
                    videoBuf = read.buffer
                    if (read.size < 0) {
                        videoEos = true
                    } else {
                        val flags = videoExtractor.sampleFlags
                        if ((flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
                            throw IOException("视频流受 DRM 加密保护，无法混流")
                        }
                        videoInfo.offset = 0
                        videoInfo.size = read.size
                        videoInfo.presentationTimeUs = videoExtractor.sampleTime.coerceAtLeast(0L)
                        videoInfo.flags = if ((flags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer.writeSampleData(outVideoTrack, videoBuf, videoInfo)
                        videoExtractor.advance()
                    }
                } else if (!audioEos) {
                    val extractor = audioExtractor!!
                    val read = readSampleGrowable(extractor, audioBuf!!)
                    audioBuf = read.buffer
                    if (read.size < 0) {
                        audioEos = true
                    } else {
                        val pts = extractor.sampleTime
                        if (pts >= 0L && pts >= lastAudioPts) {
                            val flags = extractor.sampleFlags
                            if ((flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) != 0) {
                                throw IOException("音频流受 DRM 加密保护，无法混流")
                            }
                            audioInfo.offset = 0
                            audioInfo.size = read.size
                            audioInfo.presentationTimeUs = pts
                            audioInfo.flags = if ((flags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else {
                                0
                            }
                            muxer.writeSampleData(outAudioTrack, audioBuf, audioInfo)
                            lastAudioPts = pts
                        }
                        extractor.advance()
                    }
                }
            }

            muxer.stop()
            started = false
            muxer.release()
            muxer = null

            if (!outFile.exists() || outFile.length() <= 0L) {
                throw IOException("混流输出的 MP4 文件为空")
            }
            Result.success(outFile)
        } catch (t: Throwable) {
            outFile.delete()
            if (t !is DownloadCancelledException) {
                log.warn("video tools: mux failed", t)
            }
            Result.failure(t)
        } finally {
            quietly { videoExtractor?.release() }
            quietly { audioExtractor?.release() }
            if (muxer != null) {
                if (started) quietly { muxer.stop() }
                quietly { muxer.release() }
            }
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
