plugins {
    `kotlin-dsl`
}

dependencies {
    // The app build applies AGP, so its classes, R8 and apksig included, are already on the plugin class path.
    compileOnly(libs.android.gradlePlugin)
}

gradlePlugin {
    plugins {
        register("uiDexSplit") {
            id = "bilipure.ui-dex-split"
            implementationClass = "io.github.bilipure.gradle.UiDexSplitPlugin"
        }
    }
}
