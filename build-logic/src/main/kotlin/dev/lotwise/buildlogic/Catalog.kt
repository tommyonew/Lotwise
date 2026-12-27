package dev.lotwise.buildlogic

import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.getByType

/** `gradle/libs.versions.toml`. Plugin classes do not get the generated `libs` of a build script. */
internal val Project.libs: Catalog
    get() = Catalog(extensions.getByType<VersionCatalogsExtension>().named("libs"))

internal class Catalog(private val catalog: VersionCatalog) {
    val jdk: Int get() = number("jdk")
    val compileSdk: Int get() = number("compileSdk")
    val compileSdkMinor: Int get() = number("compileSdkMinor")
    val targetSdk: Int get() = number("targetSdk")
    val minSdk: Int get() = number("minSdk")

    operator fun get(library: String): Provider<MinimalExternalModuleDependency> =
        catalog.findLibrary(library).orElseThrow { missing(library) }

    private fun number(version: String): Int =
        catalog.findVersion(version).orElseThrow { missing(version) }.requiredVersion.toInt()

    private fun missing(entry: String) =
        NoSuchElementException("gradle/libs.versions.toml has no entry '$entry'")
}
