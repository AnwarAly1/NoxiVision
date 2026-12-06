import com.android.build.api.dsl.LibraryExtension
import com.noxideus.noxivision.buildlogic.lib
import com.noxideus.noxivision.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.project
import org.gradle.kotlin.dsl.withType

/** A feature module: Android library + Compose + Hilt + ViewModel plumbing. */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("noxivision.android.library")
        pluginManager.apply("noxivision.android.compose")
        pluginManager.apply("noxivision.hilt")
        dependencies {
            add("implementation", project(":core:model"))
            add("implementation", project(":core:ui"))
            add("implementation", libs.lib("androidx-lifecycle-runtime-compose"))
            add("implementation", libs.lib("androidx-lifecycle-viewmodel-compose"))
            add("implementation", libs.lib("androidx-hilt-lifecycle-viewmodel-compose"))
            add("testImplementation", libs.lib("androidx-activity-compose"))
            add("testImplementation", libs.lib("robolectric"))
            add("testImplementation", libs.lib("roborazzi"))
        }
        configureScreenshots()
    }

    /**
     * The screens drawn on the JVM (Robolectric, Roborazzi) into build/outputs/roborazzi, with
     * `-Pscreenshots` only: the first run downloads an Android image, and the usual gate stays fast.
     */
    private fun Project.configureScreenshots() {
        extensions.configure<LibraryExtension> {
            // Robolectric reads the module's strings, drawables and fonts.
            testOptions.unitTests.isIncludeAndroidResources = true
        }
        val record = providers.gradleProperty("screenshots").isPresent
        tasks.withType<Test>().configureEach {
            if (record) {
                systemProperty("roborazzi.test.record", "true")
            } else {
                exclude("**/*ScreenshotTest*")
            }
        }
    }
}
