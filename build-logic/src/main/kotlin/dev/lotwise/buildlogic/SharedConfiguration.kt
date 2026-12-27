package dev.lotwise.buildlogic

import com.android.build.api.dsl.CommonExtension
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import io.github.takahirom.roborazzi.RoborazziExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.compose.compiler.gradle.ComposeCompilerGradlePluginExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

internal val BYTECODE = JavaVersion.VERSION_17

/** What every Android module shares. `:app` calls it too, because it is not a library. */
fun Project.configureAndroid(android: CommonExtension) {
    android.apply {
        compileSdk = libs.compileSdk
        compileSdkMinor = libs.compileSdkMinor
        defaultConfig.minSdk = libs.minSdk
        compileOptions.sourceCompatibility = BYTECODE
        compileOptions.targetCompatibility = BYTECODE
        testOptions.unitTests.isIncludeAndroidResources = true
    }
    extensions.configure<KotlinAndroidProjectExtension> {
        jvmToolchain(libs.jdk)
    }

    configureTestJvm()
    addUnitTestLibraries()
    dependencies {
        "testImplementation"(libs["androidx-test-junit"])
        "testImplementation"(libs["robolectric"])
    }

    pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") { configureCompose(android) }
    pluginManager.withPlugin("io.github.takahirom.roborazzi") { configureScreenshots() }
}

private fun Project.configureCompose(android: CommonExtension) {
    android.buildFeatures.compose = true
    extensions.configure<ComposeCompilerGradlePluginExtension> {
        stabilityConfigurationFiles.add(
            rootProject.layout.projectDirectory.file("compose-stability.conf")
        )
    }
    dependencies {
        val bom = platform(libs["androidx-compose-bom"])
        "implementation"(bom)
        "implementation"(libs["androidx-compose-foundation"])
        "implementation"(libs["androidx-compose-material3"])
        "implementation"(libs["androidx-compose-ui"])
        "implementation"(libs["androidx-compose-ui-tooling-preview"])
        "debugImplementation"(libs["androidx-compose-ui-tooling"])
        "testImplementation"(bom)
        "testImplementation"(libs["androidx-compose-ui-test-junit4"])
    }
}

@OptIn(ExperimentalRoborazziApi::class)
private fun Project.configureScreenshots() {
    extensions.configure<RoborazziExtension> {
        // Recorded images are test data and belong in git. The comparison of a failed check does not.
        outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
        compare.outputDir.set(layout.buildDirectory.dir("outputs/roborazzi"))
    }
    dependencies {
        "testImplementation"(libs["roborazzi"])
        "testImplementation"(libs["roborazzi-compose"])
    }
}

/** One test JVM at a time, with at most 1 GB, so that the build fits a computer with 8 GB. */
internal fun Project.configureTestJvm() {
    tasks.withType<Test>().configureEach {
        maxHeapSize = "1g"
        maxParallelForks = 1
        // Draw text and shapes for real, or screenshots stay empty.
        systemProperty("robolectric.graphicsMode", "NATIVE")
        systemProperty("robolectric.pixelCopyRenderMode", "hardware")
    }
}

internal fun Project.addUnitTestLibraries() {
    dependencies {
        "testImplementation"(libs["junit4"])
        "testImplementation"(libs["kotest-property"])
        "testImplementation"(libs["kotlinx-coroutines-test"])
        "testImplementation"(libs["turbine"])
    }
}
