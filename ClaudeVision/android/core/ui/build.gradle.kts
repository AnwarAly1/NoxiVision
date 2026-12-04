plugins {
    alias(libs.plugins.visionclaude.android.library)
    alias(libs.plugins.visionclaude.android.compose)
}

android {
    namespace = "com.noxideus.visionclaude.core.ui"
}

dependencies {
    api(project(":core:model"))
}
