plugins {
    alias(libs.plugins.noxivision.android.library)
    alias(libs.plugins.noxivision.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.noxideus.noxivision.core.data"
}

dependencies {
    api(project(":core:model"))
    implementation(libs.androidx.datastore)
    implementation(libs.kotlinx.serialization.json)
}
