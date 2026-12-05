package io.github.bilienhancer.app

import java.io.File
import java.util.zip.ZipFile

class HostApk private constructor(val path: String, private val copy: File?) : AutoCloseable {
    override fun close() {
        copy?.delete()
    }

    companion object {
        const val NPATCH_ORIGIN = "assets/npatch/origin.apk"

        /**
         * Under NPatch [reported] is a private copy in Bilibili's cache, which this process cannot read, and the installed
         * APK is only a stub around the original, so the original is copied out of it into [cacheDir].
         */
        fun open(reported: String, installed: String?, cacheDir: File): HostApk? {
            if (File(reported).canRead()) return HostApk(reported, null)
            if (installed == null) return null
            ZipFile(installed).use { zip ->
                val origin = zip.getEntry(NPATCH_ORIGIN) ?: return null
                val copy = File(cacheDir, "host-origin.apk")
                try {
                    zip.getInputStream(origin).use { input -> copy.outputStream().use { input.copyTo(it, 1 shl 20) } }
                } catch (t: Throwable) {
                    copy.delete()
                    throw t
                }
                return HostApk(copy.path, copy)
            }
        }
    }
}
