package dev.lotwise.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.project

/** A screen module: an Android library with Compose, Hilt, ViewModels and screenshots. */
class AndroidFeaturePlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("lotwise.android.library")
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
        pluginManager.apply("io.github.takahirom.roborazzi")
        pluginManager.apply("com.google.devtools.ksp")
        pluginManager.apply("com.google.dagger.hilt.android")

        forbidOtherFeaturesAndExchange()

        dependencies {
            // The only modules that a feature may use (SPEC.md §8).
            "implementation"(project(":core:data"))
            "implementation"(project(":core:model"))
            "implementation"(project(":core:ui"))

            "implementation"(libs["androidx-hilt-lifecycle-viewmodel-compose"])
            "implementation"(libs["androidx-lifecycle-runtime-compose"])
            "implementation"(libs["androidx-lifecycle-viewmodel-compose"])
            "implementation"(libs["hilt-android"])
            "implementation"(libs["kotlinx-collections-immutable"])
            "implementation"(libs["kotlinx-coroutines-android"])
            "ksp"(libs["hilt-compiler"])

            "testImplementation"(testFixtures(project(":core:data")))
            "testImplementation"(testFixtures(project(":core:model")))
        }
    }
}
