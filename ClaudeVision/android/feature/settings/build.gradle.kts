plugins {
    alias(libs.plugins.visionclaude.android.feature)
}

android {
    namespace = "com.noxideus.visionclaude.feature.settings"
}

dependencies {
    implementation(project(":core:network"))
    implementation(project(":core:data"))
}
