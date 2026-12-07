plugins {
    alias(libs.plugins.noxivision.android.library)
    alias(libs.plugins.noxivision.android.compose)
    alias(libs.plugins.noxivision.hilt)
}

android {
    namespace = "com.noxideus.noxivision.media.camera"
}

dependencies {
    api(project(":core:model"))
    // CameraPreviewHost exposes Preview.SurfaceProvider.
    api(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.mlkit.barcode.scanning)
}
