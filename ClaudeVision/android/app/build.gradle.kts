import java.util.Properties

plugins {
    alias(libs.plugins.visionclaude.android.application)
    alias(libs.plugins.visionclaude.android.compose)
    alias(libs.plugins.visionclaude.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.noxideus.visionclaude"

    defaultConfig {
        applicationId = "com.noxideus.visionclaude"
        versionCode = 1
        versionName = "0.1.0"

        // Meta Wearables Device Access Toolkit (ARCHITECTURE.md §7.5): "0" is Developer Mode. Real
        // values come from the git-ignored local.properties, as in Meta's sample.
        val local = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
        }
        manifestPlaceholders["mwdat_application_id"] = local.getProperty("mwdat_application_id", "0")
        manifestPlaceholders["mwdat_client_token"] = local.getProperty("mwdat_client_token", "0")

        // 64-bit only: the phone (arm64) and the emulator (x86_64). The wake word's native
        // libraries (sherpa-onnx, ONNX Runtime) would add about 30 MB per extra ABI.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":core:ui"))
    implementation(project(":feature:session"))
    implementation(project(":feature:settings"))
    implementation(project(":media:camera"))
    implementation(project(":media:audio"))
    implementation(project(":wearables"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
}
