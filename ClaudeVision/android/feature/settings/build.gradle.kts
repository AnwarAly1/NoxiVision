plugins {
    alias(libs.plugins.noxivision.android.feature)
}

android {
    namespace = "com.noxideus.noxivision.feature.settings"
}

dependencies {
    implementation(project(":core:network"))
    implementation(project(":core:data"))
}
