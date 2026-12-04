plugins {
    alias(libs.plugins.visionclaude.android.library)
    alias(libs.plugins.visionclaude.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.noxideus.visionclaude.core.data"
}

dependencies {
    api(project(":core:model"))
    implementation(libs.androidx.datastore)
    implementation(libs.kotlinx.serialization.json)
}
