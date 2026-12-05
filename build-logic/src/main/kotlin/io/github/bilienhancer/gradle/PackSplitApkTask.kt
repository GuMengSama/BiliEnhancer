package io.github.bilienhancer.gradle

import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig
import com.android.build.api.artifact.ArtifactTransformationRequest
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.time.LocalDateTime
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * `assets/ui.jar` keeps its dex stored and aligned, so ART maps it without extracting, and background dexopt can
 * compile it: ART rejects the compiled output of a bare `.dex` secondary file.
 */
abstract class PackSplitApkTask : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.NONE) abstract val inputApk: DirectoryProperty
    @get:InputDirectory @get:PathSensitive(PathSensitivity.NONE) abstract val hostDex: DirectoryProperty
    @get:Input abstract val minSdk: Property<Int>
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val storeFile: RegularFileProperty
    @get:Input abstract val storePassword: Property<String>
    @get:Input abstract val keyAlias: Property<String>
    @get:Input abstract val keyPassword: Property<String>
    @get:OutputDirectory abstract val outputApk: DirectoryProperty
    @get:Internal abstract val transformation: Property<ArtifactTransformationRequest<PackSplitApkTask>>

    @TaskAction
    fun run() {
        transformation.get().submit(this) { built ->
            val source = File(built.outputFile)
            val target = File(outputApk.get().asFile, source.name).apply { delete() }
            val unsigned = File(temporaryDir, "unsigned-${source.name}")
            repack(source, unsigned)
            sign(unsigned, target)
            target
        }
    }

    private fun repack(source: File, target: File) {
        val hostDexFiles = hostDex.get().asFile.listFiles { f -> DEX.matches(f.name) }.orEmpty().sortedBy { it.name }
        check(hostDexFiles.isNotEmpty()) { "no host dex in ${hostDex.get()}" }
        ZipFile(source).use { zip ->
            val uiDex = zip.entries().asSequence().filter { DEX.matches(it.name) }.toList()
            check(uiDex.isNotEmpty()) { "no dex in $source" }
            val uiJar = File(temporaryDir, "ui.jar")
            AlignedZip(uiJar).use { jar ->
                for (e in uiDex) jar.storeAligned(e.name, zip.getInputStream(e).use { it.readBytes() })
            }
            AlignedZip(target).use { out ->
                for (entry in zip.entries()) {
                    if (DEX.matches(entry.name) || (STALE_SIGNATURE + STALE_BASELINE_PROFILE).any { it.matches(entry.name) }) continue
                    out.copy(zip, entry)
                }
                for (f in hostDexFiles) out.storeAligned(f.name, f.readBytes())
                out.storeAligned("assets/ui.jar", uiJar.readBytes())
            }
        }
    }

    private fun sign(unsigned: File, target: File) {
        val store = KeyStore.getInstance(storeFile.get().asFile, storePassword.get().toCharArray())
        val key = store.getKey(keyAlias.get(), keyPassword.get().toCharArray()) as PrivateKey
        val chain = store.getCertificateChain(keyAlias.get()).map { it as X509Certificate }
        ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder("BiliEnhancer", KeyConfig.Jca(key), chain).build()))
            .setInputApk(unsigned)
            .setOutputApk(target)
            .setMinSdkVersion(minSdk.get())
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()
            .sign()
    }

    private companion object {
        val DEX = Regex("classes\\d*\\.dex")

        val STALE_SIGNATURE = listOf(Regex("META-INF/[^/]+\\.(SF|RSA|DSA|EC)"), Regex("META-INF/MANIFEST\\.MF"))
        val STALE_BASELINE_PROFILE = listOf(Regex("assets/dexopt/.*"))
    }
}

/** Stored `resources.arsc` and dex files need their data on a 4-byte boundary, stored native libraries on a 16 KB page. */
private class AlignedZip(file: File) : AutoCloseable {
    private val counter = CountingStream(file.outputStream().buffered())
    private val zip = ZipOutputStream(counter)

    fun copy(source: ZipFile, entry: ZipEntry) {
        val copy = ZipEntry(entry.name).apply { setTimeLocal(STAMP) }
        if (entry.method == ZipEntry.STORED) {
            copy.method = ZipEntry.STORED
            copy.size = entry.size
            copy.compressedSize = entry.size
            copy.crc = entry.crc
            copy.extra = padding(entry.name)
        }
        zip.putNextEntry(copy)
        if (!entry.isDirectory) source.getInputStream(entry).use { it.copyTo(zip) }
        zip.closeEntry()
    }

    fun storeAligned(name: String, bytes: ByteArray) {
        val entry = ZipEntry(name).apply {
            setTimeLocal(STAMP)
            method = ZipEntry.STORED
            size = bytes.size.toLong()
            compressedSize = bytes.size.toLong()
            crc = CRC32().also { it.update(bytes) }.value
            extra = padding(name)
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun padding(name: String): ByteArray {
        val align = if (name.endsWith(".so")) 16384L else 4L
        var size = ((-(counter.count + LOCAL_HEADER + name.toByteArray().size)) and (align - 1)).toInt()
        if (size == 0) return ByteArray(0)
        // A well-formed extra field is at least 4 bytes (id and length).
        if (size < 4) size += align.toInt()
        return ByteArray(size).also { it[2] = ((size - 4) and 0xff).toByte(); it[3] = ((size - 4) shr 8).toByte() }
    }

    override fun close() = zip.close()

    private class CountingStream(out: OutputStream) : FilterOutputStream(out) {
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }

    private companion object {
        const val LOCAL_HEADER = 30
        val STAMP: LocalDateTime = LocalDateTime.of(1981, 1, 1, 1, 1)
    }
}
