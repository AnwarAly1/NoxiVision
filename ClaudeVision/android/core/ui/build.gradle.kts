plugins {
    alias(libs.plugins.noxivision.android.library)
    alias(libs.plugins.noxivision.android.compose)
}

android {
    namespace = "com.noxideus.noxivision.core.ui"
}

dependencies {
    api(project(":core:model"))
}
