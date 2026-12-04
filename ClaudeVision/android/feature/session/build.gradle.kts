plugins {
    alias(libs.plugins.visionclaude.android.feature)
}

android {
    namespace = "com.noxideus.visionclaude.feature.session"
}

dependencies {
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":media:camera"))
    // The glasses preview only; DAT types stay inside :wearables.
    implementation(project(":wearables"))
}
