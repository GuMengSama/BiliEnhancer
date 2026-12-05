package io.github.bilienhancer.core

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Package boundaries and isolation invariants enforced on source files across `core/`, `hook/`, and `app/`. */
class CorePurityTest {
    private val mainRoot = File("src/main/java/io/github/bilienhancer").also {
        assertTrue("run from the module directory: ${it.absolutePath}", it.isDirectory)
    }

    private fun sourcesIn(dir: File): List<File> =
        dir.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.sortedBy { it.path }.toList()

    private fun importLines(file: File): List<String> =
        file.readLines().map(String::trim).filter { it.startsWith("import ") }

    private fun assertNoImports(pkg: String, forbidden: List<String>) {
        val dir = File(mainRoot, pkg)
        assertTrue("missing package dir: ${dir.absolutePath}", dir.isDirectory)
        val offenders = sourcesIn(dir).flatMap { file ->
            importLines(file)
                .filter { line -> forbidden.any { prefix -> line.startsWith("import $prefix") } }
                .map { "${file.relativeTo(mainRoot)}: $it" }
        }
        assertTrue("forbidden imports in $pkg/: $offenders", offenders.isEmpty())
    }

    @Test
    fun coreImportsNeitherAndroidXposedUiNorSiblingPackages() {
        assertNoImports(
            "core",
            listOf(
                "android.",
                "androidx.",
                "top.yukonga.",
                "org.luckypray.",
                "com.google.flatbuffers.",
                "io.github.libxposed.",
                "top.nkbe.",
                "io.github.bilienhancer.hook.",
                "io.github.bilienhancer.app.",
            ),
        )
    }

    @Test
    fun hookNeverImportsUiDexKitRemoteServiceOrAppPackage() {
        assertNoImports(
            "hook",
            listOf(
                "io.github.bilienhancer.app.",
                "androidx.compose.",
                "top.yukonga.",
                "org.luckypray.",
                "com.google.flatbuffers.",
                "io.github.libxposed.service.",
                "top.nkbe.",
            ),
        )
    }

    @Test
    fun appNeverImportsHookPackageOrXposedHookApi() {
        assertNoImports(
            "app",
            listOf(
                "io.github.bilienhancer.hook.",
                "io.github.libxposed.api.",
            ),
        )
    }

    @Test
    fun noLegacyXposedApiAnywhereInMainSources() {
        val offenders = sourcesIn(mainRoot).flatMap { file ->
            file.readLines().mapIndexedNotNull { idx, line ->
                if ("de.robv.android.xposed" in line || "XposedHelpers" in line) "${file.relativeTo(mainRoot)}:${idx + 1}: ${line.trim()}" else null
            }
        }
        assertTrue("legacy Xposed API is forbidden: $offenders", offenders.isEmpty())
    }

    @Test
    fun uiComponentFactoryStaysJavaToKeepHostDexSmall() {
        assertTrue(File(mainRoot, "app/UiComponentFactory.java").isFile)
        assertFalse(File(mainRoot, "app/UiComponentFactory.kt").exists())
    }

    @Test
    fun onlySponsorFetchMakesOutboundNetworkCalls() {
        val networkTokens = listOf(
            "HttpURLConnection",
            "URLConnection",
            "java.net.Socket",
            "java.net.http.",
            "okhttp3.OkHttpClient",
            "io.ktor.",
            ".openConnection(",
        )
        val offenders = sourcesIn(mainRoot)
            .filterNot { it.relativeTo(mainRoot).invariantSeparatorsPath == "hook/SponsorFetch.kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { idx, line ->
                    val hit = networkTokens.firstOrNull { it in line } ?: return@mapIndexedNotNull null
                    "${file.relativeTo(mainRoot)}:${idx + 1} ($hit)"
                }
            }
        assertTrue("unexpected outbound network code outside hook/SponsorFetch.kt: $offenders", offenders.isEmpty())
    }

    @Test
    fun coreAndHookAvoidPostApi28JvmApis() {
        val forbidden = listOf("java.lang.ClassValue")
        val offenders = listOf("core", "hook").flatMap { pkg ->
            sourcesIn(File(mainRoot, pkg)).flatMap { file ->
                file.readLines().mapIndexedNotNull { idx, line ->
                    val hit = forbidden.firstOrNull { it in line } ?: return@mapIndexedNotNull null
                    "${file.relativeTo(mainRoot)}:${idx + 1} ($hit requires API > 28)"
                }
            }
        }
        assertTrue("host-loaded code must stay API 28 compatible: $offenders", offenders.isEmpty())
    }

    @Test
    fun coreGetFieldChecksStaticModifier() {
        val offenders = sourcesIn(File(mainRoot, "core")).mapNotNull { file ->
            val text = file.readText()
            if (".getField(" in text && "Modifier.isStatic" !in text) file.relativeTo(mainRoot).path else null
        }
        assertTrue(
            "core/ files calling Class.getField() must reject static fields via Modifier.isStatic: $offenders",
            offenders.isEmpty(),
        )
    }
}
