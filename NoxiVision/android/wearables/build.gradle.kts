plugins {
    alias(libs.plugins.noxivision.android.library)
    alias(libs.plugins.noxivision.android.compose)
    alias(libs.plugins.noxivision.hilt)
}

android {
    namespace = "com.noxideus.noxivision.wearables"
}

/**
 * Meta Wearables Device Access Toolkit (DAT), pinned and kept in this module only
 * (ARCHITECTURE.md §7). Other modules see the glasses through core:model interfaces and the
 * preview composable, never through DAT types.
 */
dependencies {
    api(project(":core:model"))
    implementation(libs.mwdat.core)
    implementation(libs.mwdat.camera)
    // MockDeviceKit: debug builds only (ARCHITECTURE.md §7.4).
    debugImplementation(libs.mwdat.mockdevice)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.core)
}
