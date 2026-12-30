import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("bilienhancer.ui-dex-split")
}

android {
    namespace = "io.github.bilienhancer"
    compileSdk = 37
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "io.github.gumengsama.bilienhancer"
        minSdk = 29
        targetSdk = 37
        versionCode = 5
        versionName = "1.2.0"
        buildConfigField("boolean", "EMPTY", "false")
        // Names the mapping artifact of a CI build, whose versionCode it shares with the release before it.
        buildConfigField("String", "COMMIT", "\"${providers.environmentVariable("GITHUB_SHA").orNull?.take(7) ?: "local"}\"")
        // Bilibili ships arm64-v8a only, and the module runs in its process.
        @Suppress("ChromeOsAbiSupport")
        ndk { abiFilters += "arm64-v8a" }
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        System.getenv("SIGNING_STORE_FILE")?.let { path ->
            create("release") {
                storeFile = file(path)
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "bilienhancer"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    // 单元测试跑在 release 变体上，CI 出 APK 时不必再编一遍 debug。
    testBuildType = "release"

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // The cold-start baseline: loads and logs its start line, reads no config, installs no hook. Same id and key as
        // release, so the two install over each other.
        create("empty") {
            initWith(getByName("release"))
            buildConfigField("boolean", "EMPTY", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        fatal += "NewApi"
    }

    testOptions {
        // Hook code touches Intent and Toast; CorePurityTest keeps the pure packages off the Android API.
        unitTests.isReturnDefaultValues = true
        // Robolectric draws the module app's pages with its real strings.
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/*.version",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "kotlin-tooling-metadata.json",
                "kotlin/**",
                "DebugProbesKt.bin",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(libs.miuix.ui)
    implementation(libs.miuix.preference)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime)
    implementation(libs.compose.material.icons.core)
    // Vector rejects modules that bundle the API, so it stays compile-only.
    compileOnly(libs.libxposed.api)
    compileOnly(libs.libxposed.aidl)
    implementation(libs.libxposed.service)
    implementation(libs.npatch.remote.api)
    // UI program only: the module app scans the host APK. HostDexTask fails the build if hook code reaches it.
    implementation(libs.dexkit)

    testImplementation(libs.junit)
    // The android.jar stub of org.json returns defaults, which would hide every Kx edit.
    testImplementation(libs.org.json)
    // Adapter tests drive the hookers against fake host classes.
    testImplementation(libs.libxposed.api)
    // Compose tests of the module app's pages, run on the JVM.
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
}
