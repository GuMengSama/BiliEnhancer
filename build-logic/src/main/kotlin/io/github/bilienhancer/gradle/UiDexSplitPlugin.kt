package io.github.bilienhancer.gradle

import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import com.android.build.api.variant.ScopedArtifacts
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.register

/**
 * Splits every minified variant of the app into two programs, so the Xposed frameworks, which load each
 * `classes*.dex` of the module APK into the hooked app, load only the hook program.
 */
class UiDexSplitPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        project.pluginManager.withPlugin("com.android.application") {
            val android = project.extensions.getByType(ApplicationExtension::class.java)
            val components = project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java)
            components.onVariants { variant ->
                if (variant.isMinifyEnabled) split(project, android, components, variant)
            }
        }
    }

    private fun split(
        project: Project,
        android: ApplicationExtension,
        components: ApplicationAndroidComponentsExtension,
        variant: ApplicationVariant,
    ) {
        val build = project.layout.buildDirectory
        val host = project.tasks.register<HostDexTask>("${variant.name}HostDex") {
            group = "build"
            description = "Builds the hook program of the ${variant.name} variant."
            rules.set(project.layout.projectDirectory.file("host-rules.pro"))
            minSdk.set(variant.minSdk.apiLevel)
            libraries.from(components.sdkComponents.bootClasspath, variant.compileClasspath)
            dex.set(build.dir("intermediates/host_dex/${variant.name}"))
            mapping.set(build.file("outputs/mapping/${variant.name}/host-mapping.txt"))
        }
        variant.artifacts.forScope(ScopedArtifacts.Scope.ALL)
            .use(host)
            .toGet(ScopedArtifact.CLASSES, HostDexTask::jars, HostDexTask::dirs)

        val signing = android.buildTypes.getByName(variant.buildType!!).signingConfig
            ?: throw GradleException("Build type ${variant.buildType} has no signing config, the split APK cannot be signed.")
        val pack = project.tasks.register<PackSplitApkTask>("${variant.name}PackSplitApk") {
            group = "build"
            description = "Moves the UI program of the ${variant.name} APK into assets/ui.jar and signs the APK again."
            hostDex.set(host.flatMap { it.dex })
            minSdk.set(variant.minSdk.apiLevel)
            storeFile.set(signing.storeFile)
            storePassword.set(signing.storePassword)
            keyAlias.set(signing.keyAlias)
            keyPassword.set(signing.keyPassword)
        }
        val request = variant.artifacts.use(pack)
            .wiredWithDirectories(PackSplitApkTask::inputApk, PackSplitApkTask::outputApk)
            .toTransformMany(SingleArtifact.APK)
        pack.configure { transformation.set(request) }
    }
}
