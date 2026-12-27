pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "lotwise"

include(":app")
include(":core:data")
include(":core:exchange")
include(":core:model")
include(":core:ui")
include(":feature:market")
include(":feature:portfolio")
include(":feature:stock")
include(":feature:trade")
