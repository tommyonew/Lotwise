import dev.lotwise.buildlogic.configureAndroid

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
}

configureAndroid(android)

android {
    namespace = "dev.lotwise.app"
    defaultConfig {
        applicationId = "dev.lotwise.app"
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:exchange"))
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(project(":feature:market"))
    implementation(project(":feature:portfolio"))
    implementation(project(":feature:stock"))
    implementation(project(":feature:trade"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.adaptive)
    implementation(libs.androidx.adaptive.layout)
    implementation(libs.androidx.adaptive.navigation3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.core)
    ksp(libs.hilt.compiler)

    testImplementation(testFixtures(project(":core:data")))
    testImplementation(testFixtures(project(":core:exchange")))
    testImplementation(testFixtures(project(":core:model")))
    testImplementation(testFixtures(project(":core:ui")))
    // The tests end the database or replace it. Its type comes from Room.
    testImplementation(libs.androidx.room3.runtime)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
}
