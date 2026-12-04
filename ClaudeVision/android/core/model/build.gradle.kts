plugins {
    alias(libs.plugins.visionclaude.jvm.library)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.javax.inject)
}

// VisionModeTest reads the iOS source to check the built-in modes are copied verbatim.
tasks.withType<Test>().configureEach {
    inputs.file(layout.projectDirectory.file("../../../ios/ClaudeVision/Models/VisionMode.swift"))
        .withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("iosVisionModes")
}
