plugins {
    alias(libs.plugins.noxivision.android.feature)
}

android {
    namespace = "com.noxideus.noxivision.feature.session"
}

dependencies {
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":media:camera"))
    // The glasses preview only; DAT types stay inside :wearables.
    implementation(project(":wearables"))
}
