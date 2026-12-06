package com.noxideus.noxivision.core.ui.component

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.noxideus.noxivision.core.ui.theme.NoxiVisionTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * The splash held at moments of its timeline, drawn on the JVM for looking at (android/design/README.md):
 * `./gradlew :core:ui:testDebugUnitTest -Pscreenshots --tests '*ScreenshotTest*'`; the pictures land
 * in core/ui/build/outputs/roborazzi. Times count from the screen appearing.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SplashScreenshotTest {

    @Test
    fun tracing() = shoot(900)

    @Test
    fun resolving() = shoot(1_450)

    @Test
    fun landing() = shoot(2_000)

    @Test
    fun complete() = shoot(2_900)

    @Test
    fun sheen() = shoot(3_280)

    @Test
    fun ready() = shoot(4_700)

    private fun shoot(atMs: Long) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        // Robolectric's default theme has an action bar; the app has none.
        activity.actionBar?.hide()
        activity.setContent {
            NoxiVisionTheme {
                NoxiSplash(
                    steps = listOf("Waking up", "Pairing glasses", "Linking Claude Code", "Ready"),
                    onFinished = {},
                    frozenAtMs = atMs,
                )
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        captureScreenRoboImage("build/outputs/roborazzi/splash_${atMs}ms.png")
    }
}
