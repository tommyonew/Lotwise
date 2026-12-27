package dev.lotwise.buildlogic

import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * An Android library with tests on Robolectric.
 *
 * It also sets up Compose when the module applies the Compose compiler plugin, and screenshots
 * when it applies Roborazzi.
 */
class AndroidLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")

        extensions.configure<LibraryExtension> {
            configureAndroid(this)
            // A library has no targetSdk of its own, and Robolectric simulates the one it finds.
            testOptions.targetSdk = libs.targetSdk
        }
    }
}
