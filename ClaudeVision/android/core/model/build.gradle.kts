plugins {
    alias(libs.plugins.visionclaude.jvm.library)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.javax.inject)
}

// VisionModeTest and SpeechTest read the iOS sources to check modes and voices are copied verbatim.
tasks.withType<Test>().configureEach {
    inputs.file(layout.projectDirectory.file("../../../ios/ClaudeVision/Models/VisionMode.swift"))
        .withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("iosVisionModes")
    inputs.file(layout.projectDirectory.file("../../../ios/ClaudeVision/Services/SpeechManager.swift"))
        .withPathSensitivity(PathSensitivity.NONE)
        .withPropertyName("iosSpeechManager")
}
