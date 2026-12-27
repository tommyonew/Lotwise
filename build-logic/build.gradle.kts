plugins {
    `kotlin-dsl`
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())
}

dependencies {
    implementation(pluginArtifact(libs.plugins.android.library))
    implementation(pluginArtifact(libs.plugins.hilt))
    implementation(pluginArtifact(libs.plugins.kotlin.compose))
    implementation(pluginArtifact(libs.plugins.kotlin.jvm))
    implementation(pluginArtifact(libs.plugins.ksp))
    implementation(pluginArtifact(libs.plugins.roborazzi))

    testImplementation(gradleTestKit())
    testImplementation(libs.junit4)
}

gradlePlugin {
    plugins {
        register("kotlinLibrary") {
            id = "lotwise.kotlin.library"
            implementationClass = "dev.lotwise.buildlogic.KotlinLibraryPlugin"
        }
        register("androidLibrary") {
            id = "lotwise.android.library"
            implementationClass = "dev.lotwise.buildlogic.AndroidLibraryPlugin"
        }
        register("androidFeature") {
            id = "lotwise.android.feature"
            implementationClass = "dev.lotwise.buildlogic.AndroidFeaturePlugin"
        }
    }
}

tasks.test {
    maxHeapSize = "1g"
    maxParallelForks = 1
    // The sample projects of the tests use the real catalog, so a change to it needs a new run.
    inputs.file("../gradle/libs.versions.toml").withPathSensitivity(PathSensitivity.NONE)
}

/** The library behind a plugin id, so that the catalog names each plugin only once. */
fun pluginArtifact(plugin: Provider<PluginDependency>): Provider<String> =
    plugin.map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" }
