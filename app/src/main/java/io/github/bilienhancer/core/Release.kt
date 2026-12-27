package io.github.bilienhancer.core

import org.json.JSONObject

/** The installable file of a [Release]. [sha256] is null for one GitHub gives no digest for. */
data class Apk(val url: String, val size: Long, val sha256: String?)

/** A published version of the module, with the address of its [page]. */
data class Release(val version: String, val notes: String, val page: String, val apk: Apk?) {
    /** In the order of semantic versions: 1.9.0, 1.10.0-beta.2, 1.10.0-beta.10, 1.10.0. */
    fun isNewerThan(installed: String): Boolean {
        val mine = numbers(version)
        val theirs = numbers(installed)
        for (i in 0 until maxOf(mine.size, theirs.size)) {
            val order = mine.getOrElse(i) { 0 }.compareTo(theirs.getOrElse(i) { 0 })
            if (order != 0) return order > 0
        }
        val mineBefore = preRelease(version)
        val theirsBefore = preRelease(installed)
        if (mineBefore.isEmpty() || theirsBefore.isEmpty()) return mineBefore.isEmpty() && theirsBefore.isNotEmpty()
        for ((a, b) in mineBefore zip theirsBefore) {
            val order = compareValues(a.toIntOrNull() ?: Int.MAX_VALUE, b.toIntOrNull() ?: Int.MAX_VALUE).takeIf { it != 0 } ?: a.compareTo(b)
            if (order != 0) return order > 0
        }
        return mineBefore.size > theirsBefore.size
    }

    companion object {
        /** Reads GitHub's answer for one release. */
        fun parse(json: String): Release {
            val release = JSONObject(json)
            val assets = release.getJSONArray("assets")
            val apk = (0 until assets.length()).map(assets::getJSONObject).firstOrNull { it.getString("name").endsWith(".apk") }
            return Release(
                version = release.getString("tag_name").removePrefix("v"),
                notes = if (release.isNull("body")) "" else plain(release.getString("body")),
                page = release.getString("html_url"),
                apk = apk?.let { Apk(it.getString("browser_download_url"), it.getLong("size"), sha256(it.optString("digest"))) },
            )
        }

        private fun sha256(digest: String) = digest.removePrefix("sha256:").takeIf { it != digest }

        private fun numbers(version: String) = version.substringBefore('+').substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

        private fun preRelease(version: String) = version.substringBefore('+').substringAfter('-', "").split('.').filter(String::isNotEmpty)

        /** The Markdown of release notes as text to read. */
        private fun plain(markdown: String) = markdown
            .replace("\r", "")
            .replace(Regex("(?m)^#{1,6} +"), "")
            .replace(Regex("(?m)^( *)[-*] +"), "$1• ")
            .replace(Regex("""\*\*(.+?)\*\*"""), "$1")
            .replace(Regex("""\[([^]]+)]\([^)]+\)"""), "$1")
            .replace("`", "")
            .trim()
    }
}
