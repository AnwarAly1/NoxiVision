plugins {
    alias(libs.plugins.visionclaude.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(project(":core:model"))
    api(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.okhttp.mockwebserver3)
}

// Opt-in run against the real channel server: -PchannelServer=/abs/path/ClaudeVision/channel/server.ts
val channelServer = providers.gradleProperty("channelServer")
tasks.withType<Test>().configureEach {
    inputs.property("channelServer", channelServer.orElse(""))
    if (channelServer.isPresent) systemProperty("vc.channelServer", channelServer.get())
}
