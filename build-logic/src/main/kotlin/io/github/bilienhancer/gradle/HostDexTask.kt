package io.github.bilienhancer.gradle

import com.android.tools.r8.ArchiveProgramResourceProvider
import com.android.tools.r8.CompilationMode
import com.android.tools.r8.Diagnostic
import com.android.tools.r8.DexIndexedConsumer
import com.android.tools.r8.DiagnosticsHandler
import com.android.tools.r8.R8
import com.android.tools.r8.R8Command
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The compile class path is a library, so every program class that is also on it draws an info line. */
private object IgnoreInfo : DiagnosticsHandler {
    override fun info(info: Diagnostic) = Unit
}

@CacheableTask
abstract class HostDexTask : DefaultTask() {
    @get:Classpath abstract val jars: ListProperty<RegularFile>
    @get:Classpath abstract val dirs: ListProperty<Directory>
    @get:Classpath abstract val libraries: ConfigurableFileCollection
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val rules: RegularFileProperty
    @get:Input abstract val minSdk: Property<Int>

    @get:Input abstract val uiOnlyPackages: ListProperty<String>

    @get:OutputDirectory abstract val dex: DirectoryProperty
    @get:OutputFile abstract val mapping: RegularFileProperty

    init {
        uiOnlyPackages.convention(
            listOf(
                "androidx.compose.",
                "top.yukonga.",
                "org.luckypray.dexkit.",
                "com.google.flatbuffers.",
                "io.github.libxposed.service.",
                "io.github.libxposed.api.",
                "top.nkbe.",
            ),
        )
    }

    @TaskAction
    fun run() {
        val out = dex.get().asFile.apply { deleteRecursively(); mkdirs() }
        val mappingFile = mapping.get().asFile.apply { parentFile.mkdirs() }
        val program = jars.get().map { it.asFile } + dirs.get().mapIndexed { i, dir -> jarOf(dir.asFile, File(temporaryDir, "classes$i.jar")) }
        val command = R8Command.builder(IgnoreInfo)
            .addLibraryFiles(libraries.files.map { it.toPath() })
            .addProguardConfigurationFiles(rules.get().asFile.toPath())
            .setMinApiLevel(minSdk.get())
            .setMode(CompilationMode.RELEASE)
            .setProguardMapOutputPath(mappingFile.toPath())
            .setProgramConsumer(DexIndexedConsumer.DirectoryConsumer(out.toPath()))
            .apply {
                // Archive providers carry no data resources, so keep rules embedded in dependency jars cannot become roots.
                program.forEach { addProgramResourceProvider(ArchiveProgramResourceProvider.fromArchive(it.toPath())) }
            }
            .build()
        R8.run(command)
        checkNoUiCode(mappingFile)
    }

    private fun jarOf(dir: File, jar: File): File {
        ZipOutputStream(jar.outputStream().buffered()).use { zip ->
            for (file in dir.walkTopDown().filter { it.isFile && it.extension == "class" }.sortedBy { it.path }) {
                zip.putNextEntry(ZipEntry(file.relativeTo(dir).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return jar
    }

    private fun checkNoUiCode(mappingFile: File) {
        val prefixes = uiOnlyPackages.get()
        val allowedHostAppClass = "io.github.bilienhancer.app.UiComponentFactory"
        // A mapping line that starts in column 0 and ends in a colon is one class that survived into the dex.
        val leaked = mappingFile.useLines { lines ->
            lines.filter { it.isNotEmpty() && it[0] != ' ' && it[0] != '#' && it.endsWith(":") }
                .map { it.substringBefore(" -> ") }
                .filter { name ->
                    prefixes.any(name::startsWith) ||
                        (name.startsWith("io.github.bilienhancer.app.") && name != allowedHostAppClass)
                }
                .toList()
        }
        if (leaked.isEmpty()) return
        throw GradleException(
            "Hook code reaches UI code: the host dex of $path holds ${leaked.size} forbidden classes (${prefixes.joinToString { "$it*" }} or io.github.bilienhancer.app.* except UiComponentFactory), " +
                "among them ${leaked.take(3).joinToString()}. Only the UI program may hold them. " +
                "Add `-whyareyoukeeping class <name>` to host-rules.pro to see what references one. Mapping: $mappingFile",
        )
    }
}
