import com.android.build.api.dsl.LibraryExtension
import com.noxideus.noxivision.buildlogic.lib
import com.noxideus.noxivision.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.withType

/**
 * Screens drawn on the JVM (Robolectric, Roborazzi) into build/outputs/roborazzi, with
 * `-Pscreenshots` only: the first run downloads an Android image, and the usual gate stays fast
 * (android/design/README.md). For an Android library with Compose.
 */
class AndroidScreenshotsConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        dependencies {
            add("testImplementation", libs.lib("androidx-activity-compose"))
            add("testImplementation", libs.lib("robolectric"))
            add("testImplementation", libs.lib("roborazzi"))
        }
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
