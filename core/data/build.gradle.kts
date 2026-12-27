plugins {
    id("lotwise.android.library")
    alias(libs.plugins.androidx.room3)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

android {
    namespace = "dev.lotwise.core.data"
    testFixtures.enable = true
}

room3 {
    schemaDirectory(layout.projectDirectory.dir("schemas"))
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.collections.immutable)
    api(libs.kotlinx.coroutines.core)
    // Not api: a feature must not see the exchange (SPEC.md §8).
    implementation(project(":core:exchange"))

    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.sqlite.framework)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.coroutines.android)
    ksp(libs.androidx.room3.compiler)
    ksp(libs.hilt.compiler)

    testImplementation(testFixtures(project(":core:exchange")))
    testImplementation(testFixtures(project(":core:model")))
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
}
