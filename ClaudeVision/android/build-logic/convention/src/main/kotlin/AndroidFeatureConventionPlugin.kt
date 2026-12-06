import com.noxideus.noxivision.buildlogic.lib
import com.noxideus.noxivision.buildlogic.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.project

/** A feature module: Android library + Compose + Hilt + ViewModel plumbing, and its screens drawn on the JVM. */
class AndroidFeatureConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("noxivision.android.library")
        pluginManager.apply("noxivision.android.compose")
        pluginManager.apply("noxivision.hilt")
        pluginManager.apply("noxivision.android.screenshots")
        dependencies {
            add("implementation", project(":core:model"))
            add("implementation", project(":core:ui"))
            add("implementation", libs.lib("androidx-lifecycle-runtime-compose"))
            add("implementation", libs.lib("androidx-lifecycle-viewmodel-compose"))
            add("implementation", libs.lib("androidx-hilt-lifecycle-viewmodel-compose"))
        }
    }
}
