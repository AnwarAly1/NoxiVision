plugins {
    alias(libs.plugins.visionclaude.jvm.library)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.javax.inject)
}
