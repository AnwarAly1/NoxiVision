import com.android.build.api.dsl.LibraryExtension
import com.noxideus.noxivision.buildlogic.Sdk
import com.noxideus.noxivision.buildlogic.configureAndroidCommon
import com.noxideus.noxivision.buildlogic.lib
import com.noxideus.noxivision.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        extensions.configure<LibraryExtension> {
            configureAndroidCommon(this)
            testOptions.targetSdk = Sdk.TARGET
        }
        dependencies {
            add("testImplementation", libs.lib("junit"))
            add("testImplementation", libs.lib("truth"))
            add("testImplementation", libs.lib("turbine"))
            add("testImplementation", libs.lib("kotlinx-coroutines-test"))
        }
    }
}
