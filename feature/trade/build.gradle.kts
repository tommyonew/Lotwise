plugins {
    id("lotwise.android.feature")
}

android {
    namespace = "dev.lotwise.feature.trade"
}

dependencies {
    testImplementation(testFixtures(project(":core:ui")))
}
