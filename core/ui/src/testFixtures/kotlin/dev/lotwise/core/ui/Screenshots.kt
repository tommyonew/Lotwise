package dev.lotwise.core.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.RoborazziComposeSetupOption
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.fontScale

/**
 * Takes the four pictures that SPEC.md §9 asks of every screen: `<name>-phone-light.png`,
 * `<name>-phone-dark.png`, `<name>-tablet.png` and `<name>-large-text.png`, which has text at 200%.
 *
 * The test needs Robolectric and no Compose rule. [content] gets the theme and a surface of the
 * size of the whole screen. An open dialog is in the picture too.
 *
 * As every screenshot, it does nothing unless a Roborazzi task records or verifies.
 */
@OptIn(ExperimentalRoborazziApi::class)
fun captureScreen(name: String, content: @Composable () -> Unit) {
    ScreenVariant.entries.forEach { variant ->
        val options = RoborazziComposeOptions {
            addOption(
                object : RoborazziComposeSetupOption {
                    override fun configure(
                        configBuilder: RoborazziComposeSetupOption.ConfigBuilder,
                    ) = configBuilder.addRobolectricQualifier(variant.qualifiers)
                },
            )
            fontScale(variant.fontScale)
        }
        captureRoboImage("$name-${variant.suffix}.png", roborazziComposeOptions = options) {
            LotwiseTheme { Surface(Modifier.fillMaxSize(), content = content) }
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
