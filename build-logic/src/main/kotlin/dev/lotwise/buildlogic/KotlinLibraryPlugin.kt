package dev.lotwise.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** A pure Kotlin module, without any Android type: the trading rules and the exchange. */
class KotlinLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        pluginManager.apply("java-test-fixtures")

        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(libs.jdk)
            compilerOptions {
                jvmTarget.set(JvmTarget.fromTarget(BYTECODE.toString()))
                // Hides what only newer JDKs have. Kotlin would otherwise compile
                // `list.removeFirst()` to a Java 21 method that Android 14 and older do not know.
                freeCompilerArgs.add("-Xjdk-release=$BYTECODE")
            }
        }
        tasks.withType<JavaCompile>().configureEach {
            options.release.set(BYTECODE.toString().toInt())
        }

        configureTestJvm()
        addUnitTestLibraries()
    }
}
