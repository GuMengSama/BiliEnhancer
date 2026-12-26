package io.github.bilienhancer.core

import java.io.IOException
import org.json.JSONObject

/** Bilibili's own AI summary of a video: a [gist] of the whole, and an [outline] that points into it. */
class AiSummary(val gist: String, val outline: List<Point>) {
    /** One line of the outline, about what starts at [second]. A [heading] opens a chapter, and the lines after it belong to it. */
    data class Point(val second: Long, val text: String, val heading: Boolean) {
        val clock: String get() = Timecode.clock(second)
    }

    /** All of it, for the clipboard. */
    fun plainText(): String {
        val lines = outline.map { "${if (it.heading) "" else "  "}${it.clock} ${it.text}" }
        return listOf(gist, lines.joinToString("\n")).filter(String::isNotEmpty).joinToString("\n\n")
    }

    companion object {
        /** Reads a `view/conclusion/get` [reply]. The message of a failure is for the person to read. */
        fun parse(reply: String): Result<AiSummary> {
            val root = runCatching { JSONObject(reply) }.getOrNull()
            val data = root?.optJSONObject("data")
            val isOffered = root?.optInt("code", -1) == 0 && data?.optInt("code") == 0
            val summary = data?.optJSONObject("model_result")?.takeIf { isOffered }?.let { AiSummary(it.text("summary"), outlineOf(it)) }
            if (summary != null && (summary.gist.isNotEmpty() || summary.outline.isNotEmpty())) return Result.success(summary)
            return Result.failure(IOException(whyNone(root, data)))
        }

        private fun outlineOf(model: JSONObject): List<Point> = model.optJSONArray("outline").objects().flatMap { chapter ->
            val lines = chapter.optJSONArray("part_outline").objects().map { pointOf(it, "content", heading = false) }
            listOf(pointOf(chapter, "title", heading = true)) + lines
        }.filter { it.text.isNotEmpty() }

        private fun pointOf(json: JSONObject, key: String, heading: Boolean) =
            Point(json.optLong("timestamp").coerceAtLeast(0), json.text(key), heading)

        /** `data.code` is 1 for a video without speech or subtitles, or one the site has not got to, and -1 for one it never summarizes. */
        private fun whyNone(root: JSONObject?, data: JSONObject?): String {
            val refusal = root?.optInt("code", -1) ?: return "B 站的回复读不懂"
            return when {
                refusal != 0 -> listOf("B 站返回 $refusal", root.text("message")).filter(String::isNotEmpty).joinToString("，")
                data?.optInt("code") == -1 -> "B 站不提供这个视频的 AI 总结"
                else -> "这个视频还没有 AI 总结，没有人声和字幕的视频一般不会有"
            }
        }

        private fun JSONObject.text(key: String): String = (opt(key) as? String).orEmpty().trim()
    }
}
