package io.github.bilienhancer.core

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure packages run in JVM tests only because nothing in them touches Android or Xposed. */
class CorePurityTest {
    @Test
    fun coreImportsNeitherAndroidNorXposed() {
        val core = File("src/main/java/io/github/bilienhancer/core")
        assertTrue("run from the module directory: ${core.absolutePath}", core.isDirectory)
        val offenders = core.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().filter { it.startsWith("import android.") || it.startsWith("import io.github.libxposed.") }
                .map { "${file.name}: $it" }
        }.toList()
        assertTrue(offenders.toString(), offenders.isEmpty())
    }
}
