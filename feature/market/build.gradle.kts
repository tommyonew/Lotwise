plugins {
    id("lotwise.android.feature")
}

android {
    namespace = "dev.lotwise.feature.market"
}

dependencies {
    testImplementation(testFixtures(project(":core:ui")))
}
