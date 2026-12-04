plugins {
    alias(libs.plugins.visionclaude.android.library)
    alias(libs.plugins.visionclaude.hilt)
}

android {
    namespace = "com.noxideus.visionclaude.media.audio"
}

dependencies {
    api(project(":core:model"))
    implementation(project(":core:network"))
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.core)
}
