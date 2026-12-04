pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "VisionClaude"

include(":app")
include(":core:model")
include(":core:network")
include(":core:data")
include(":core:ui")
include(":media:camera")
include(":media:audio")
include(":wearables")
include(":feature:session")
include(":feature:settings")
// Later phases: :wearables (P6).
