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
        // The "Hey Claude" wake word (ARCHITECTURE.md §6.6): sherpa-onnx publishes its Android
        // library and its models only as GitHub release files. gradle/verification-metadata.xml
        // pins their SHA-256; nothing else is fetched from here.
        ivy {
            name = "sherpaOnnxReleases"
            url = uri("https://github.com/k2-fsa/sherpa-onnx/releases/download")
            patternLayout {
                // Library: v2.0.3/sherpa-onnx-2.0.3.aar
                artifact("v[revision]/[module]-[revision].[ext]")
            }
            metadataSources { artifact() }
            content { includeGroup("com.k2fsa.sherpa-onnx") }
        }
        ivy {
            name = "sherpaOnnxModels"
            url = uri("https://github.com/k2-fsa/sherpa-onnx/releases/download")
            patternLayout {
                // Models: kws-models/<model>.tar.bz2, tts-models/<model>.tar.bz2
                artifact("[revision]/[module].[ext]")
            }
            metadataSources { artifact() }
            content { includeGroup("com.k2fsa.sherpa-onnx.models") }
        }
    }
}

rootProject.name = "NoxiVision"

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
