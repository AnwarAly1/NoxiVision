package com.noxideus.visionclaude.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

/** SDK levels for every Android module (docs/ARCHITECTURE.md §1). */
object Sdk {
    const val COMPILE = 37
    /** Android 17 QPR2 (platform `android-37.2`): Compose 1.13 requires compiling against 37.1+. */
    const val COMPILE_MINOR = 2
    const val TARGET = 37
    const val MIN = 29
    /** Installed in the user-owned SDK; avoids AGP 9.5 downloading its 36.0.0 default. */
    const val BUILD_TOOLS = "37.0.0"
}

val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

fun VersionCatalog.lib(alias: String) = findLibrary(alias).get()

/**
 * Shared Android configuration. With AGP 9's built-in Kotlin, Kotlin's jvmTarget
 * defaults to compileOptions.targetCompatibility, so only Java needs setting.
 */
internal fun configureAndroidCommon(extension: CommonExtension) {
    extension.apply {
        compileSdk = Sdk.COMPILE
        compileSdkMinor = Sdk.COMPILE_MINOR
        buildToolsVersion = Sdk.BUILD_TOOLS
        defaultConfig.minSdk = Sdk.MIN
        compileOptions.sourceCompatibility = JavaVersion.VERSION_17
        compileOptions.targetCompatibility = JavaVersion.VERSION_17
        // JVM unit tests: android.* stubs return defaults instead of throwing.
        testOptions.unitTests.isReturnDefaultValues = true
    }
}
