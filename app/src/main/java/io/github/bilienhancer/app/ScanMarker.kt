package io.github.bilienhancer.app

import java.io.File

class ScanMarker(private val file: File) {
    fun interrupted(key: String): Boolean = file.isFile && file.readText() == key

    fun begin(key: String) {
        file.writeText(key)
    }

    fun end() {
        file.delete()
    }
}
