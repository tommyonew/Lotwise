package dev.lotwise.core.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.robolectric.RuntimeEnvironment

/**
 * Takes the four pictures that SPEC.md §9 asks of every screen: `<name>-phone-light.png`,
 * `<name>-phone-dark.png`, `<name>-tablet.png` and `<name>-large-text.png`, which has text at 200%.
 *
 * The test runs on Robolectric and has no Compose rule. [content] gets the theme and a surface of
 * the size of the whole screen. An open dialog is in the picture too. An endless animation, such as
 * that of [LoadingState], stands still.
 *
 * Without a Roborazzi task that records or verifies, it only shows the content four times.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalRoborazziApi::class)
fun captureScreen(name: String, content: @Composable () -> Unit) {
    ScreenVariant.entries.forEach { variant ->
        RuntimeEnvironment.setQualifiers(variant.qualifiers)
        RuntimeEnvironment.setFontScale(variant.fontScale)
        // Not Roborazzi's own function for a composable: it uses the real clock of the screen, which
        // never comes to rest under an endless animation.
        runComposeUiTest {
            setContent {
                LotwiseTheme { Surface(Modifier.fillMaxSize(), content = content) }
            }
            waitForIdle()
            // Compose keeps what it has drawn, but Android sometimes throws it away behind its back.
            // Without a new drawing, almost every second picture shows an empty window.
            onAllNodes(isRoot()).fetchSemanticsNodes().forEach {
                (it.root as ViewRootForTest).view.invalidate()
            }
            captureScreenRoboImage("$name-${variant.suffix}.png")
        }
    }
}

private enum class ScreenVariant(
    val suffix: String,
    val qualifiers: String,
    val fontScale: Float = 1f,
) {
    PhoneLight("phone-light", "w360dp-h800dp-port-notnight-xhdpi"),
    PhoneDark("phone-dark", "w360dp-h800dp-port-night-xhdpi"),
    Tablet("tablet", "w1280dp-h800dp-land-notnight-hdpi"),
    LargeText("large-text", "w360dp-h800dp-port-notnight-xhdpi", fontScale = 2f),
}
