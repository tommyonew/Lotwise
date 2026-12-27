plugins {
    id("lotwise.android.library")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "dev.lotwise.core.ui"
    testFixtures.enable = true
}

dependencies {
    api(project(":core:model"))

    implementation(libs.kotlinx.collections.immutable)

    testImplementation(testFixtures(project(":core:model")))

    // For the screenshot helper that every module with a screen uses.
    testFixturesImplementation(platform(libs.androidx.compose.bom))
    testFixturesImplementation(libs.androidx.compose.foundation)
    testFixturesImplementation(libs.androidx.compose.material3)
    testFixturesImplementation(libs.roborazzi)
    testFixturesImplementation(libs.androidx.compose.ui.test.junit4)
    testFixturesImplementation(libs.robolectric)
}
