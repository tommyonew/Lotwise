package dev.lotwise.buildlogic

import com.android.build.api.dsl.ApplicationExtension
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

private const val BUILD_LOGIC_TEST = ":build-logic:test"
private val ROBORAZZI_COPY_TASK = Regex("(finalizeTest|restoreOutputDir)Roborazzi.*")
private val ROBORAZZI_RECORD_TASK = Regex("(record|verifyAndRecord)Roborazzi.+")
private val LINT_OF_TESTS = Regex("lintAnalyze.+(UnitTest|AndroidTest)")
private val GENERATOR_FOR_UNIT_TESTS =
    Regex("ksp.+UnitTestKotlin|hilt(AggregateDeps|JavaCompile).+UnitTest")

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
    letLintWaitForGeneratedCode()

    pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") { configureCompose(android) }
    pluginManager.withPlugin("io.github.takahirom.roborazzi") { configureScreenshots() }
}

/**
 * Lint of the tests also reads the Java code that KSP and Hilt generate for the unit tests, but the
 * Android plugin does not tell Gradle about it. Without this order, one of them can rewrite that
 * code while lint reads it, and lint then fails because a file is gone.
 */
private fun Project.letLintWaitForGeneratedCode() {
    tasks.named { LINT_OF_TESTS.matches(it) }.configureEach {
        mustRunAfter(tasks.named { GENERATOR_FOR_UNIT_TESTS.matches(it) })
    }
}

private fun Project.configureCompose(android: CommonExtension) {
    android.buildFeatures.compose = true
    extensions.configure<ComposeCompilerGradlePluginExtension> {
        stabilityConfigurationFiles.add(
            rootProject.layout.projectDirectory.file("compose-stability.conf"),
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
        // Holds the empty activity of createComposeRule(). The tests of a library merge it into a
        // manifest of their own, but those of an app run with the manifest of the app.
        val emptyActivity = libs["androidx-compose-ui-test-manifest"]
        if (android is ApplicationExtension) {
            "debugImplementation"(emptyActivity)
        } else {
            "testImplementation"(emptyActivity)
        }
    }
}

@OptIn(ExperimentalRoborazziApi::class)
private fun Project.configureScreenshots() {
    extensions.configure<RoborazziExtension> {
        // Recorded images are test data and belong in git. The comparison of a failed check does not.
        outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
        compare.outputDir.set(layout.buildDirectory.dir("outputs/roborazzi"))
    }
    // Roborazzi takes its output folder for build output and copies the images of earlier or cached
    // runs back into it. Ours is source, where a deleted image would return that way.
    tasks.named { ROBORAZZI_COPY_TASK.matches(it) }.configureEach { enabled = false }
    // So only the test itself writes an image, and a test that records has to run every time.
    tasks.withType<Test>().configureEach {
        outputs.upToDateWhen { !recordsScreenshots() }
        outputs.doNotCacheIf("it records screenshots") { recordsScreenshots() }
    }
    dependencies {
        "testImplementation"(libs["roborazzi"])
        "testImplementation"(libs["roborazzi-compose"])
    }
}

private fun Project.recordsScreenshots(): Boolean =
    gradle.taskGraph.allTasks.any { it.project == this && ROBORAZZI_RECORD_TASK.matches(it.name) }

/** One test JVM at a time, with at most 1 GB, so that the build fits a computer with 8 GB. */
internal fun Project.configureTestJvm() {
    val hasTests = provider { !fileTree("src/test") { include("**/*.kt") }.isEmpty }
    tasks.withType<Test>().configureEach {
        maxHeapSize = "1g"
        maxParallelForks = 1
        // Hilt hands Gradle a jar of generated classes even in a module without tests, and Gradle
        // then complains that it found no test in it. Once a module has a test, this check is on.
        failOnNoDiscoveredTests.set(hasTests)
        // Gradle runs an included build next to the main one, whatever org.gradle.parallel says. So
        // when a build asks for the tests of both, as the gate does, those of build-logic go first.
        if (BUILD_LOGIC_TEST in gradle.startParameter.taskNames) {
            dependsOn(gradle.includedBuild("build-logic").task(":test"))
        }
        // Roborazzi captures what Android really draws, shadows included.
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
