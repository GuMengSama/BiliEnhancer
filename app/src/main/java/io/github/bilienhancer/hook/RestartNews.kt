package io.github.bilienhancer.hook

import io.github.bilienhancer.core.Logger
import java.io.File

/**
 * Whether Bilibili started with other settings than it last reported. The module app keeps saying that a change waits for a
 * restart until a report shows it was applied, and a start on which every hook point installs sends none by itself.
 */
class RestartNews(private val file: File, private val startedWith: () -> Map<String, String>?, private val log: Logger) {
    fun pending(): Boolean {
        val now = text() ?: return false
        return try {
            !file.isFile || file.readText() != now
        } catch (t: Throwable) {
            log.warn("restart: cannot read $file", t)
            false
        }
    }

    fun told() {
        val now = text() ?: return
        try {
            file.parentFile?.mkdirs()
            file.writeText(now)
        } catch (t: Throwable) {
            log.warn("restart: not saved", t)
        }
    }

    private fun text() = startedWith()?.toString()
}
