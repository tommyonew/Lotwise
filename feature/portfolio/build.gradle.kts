import com.android.build.api.variant.HostTestBuilder

plugins {
    id("lotwise.android.feature")
}

android {
    namespace = "dev.lotwise.feature.portfolio"
}

androidComponents {
    // The Android plugin creates unit tests for debug only. Release needs them here, to prove that
    // it does not contain the debug "Connection" menu.
    beforeVariants(selector().withBuildType("release")) {
        it.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}

dependencies {
    testImplementation(testFixtures(project(":core:ui")))
}
