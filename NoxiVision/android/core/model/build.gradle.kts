plugins {
    alias(libs.plugins.noxivision.jvm.library)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.javax.inject)
}

// VisionModeTest and SpeechTest read the iOS app's NoxiCore sources, to check both apps have the same
// modes, mode choices and voices.
tasks.withType<Test>().configureEach {
    listOf("VisionMode", "CustomModeChoices", "Speech").forEach { name ->
        inputs.file(layout.projectDirectory.file("../../../ios/NoxiCore/Sources/NoxiCore/$name.swift"))
            .withPathSensitivity(PathSensitivity.NONE)
            .withPropertyName("ios$name")
    }
}
