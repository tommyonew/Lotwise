plugins {
    id("lotwise.kotlin.library")
}

dependencies {
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)

    testImplementation(testFixtures(project(":core:model")))
}
