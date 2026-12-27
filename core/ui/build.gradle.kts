plugins {
    id("lotwise.android.library")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "dev.lotwise.core.ui"
}

dependencies {
    api(project(":core:model"))

    implementation(libs.kotlinx.collections.immutable)

    testImplementation(testFixtures(project(":core:model")))
}
