package dev.lotwise.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComponentScreenshotTest {
    private val rise = PriceChange(last = Price(810), reference = Price(800))
    private val fall = PriceChange(last = Price(995), reference = Price(1_000))

    @Test
    fun `texts, notice, flash colours and icons`() = captureScreen("components") {
        Column(verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.medium)) {
            StaleNotice(since = "14:03:09")
            Column(
                modifier = Modifier.padding(horizontal = LotwiseTheme.spacing.medium),
                verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small),
            ) {
                RupiahText(
                    amount = Rupiah(-9_999_999_999_999),
                    style = MaterialTheme.typography.headlineLarge,
                )
                RupiahText(Rupiah(11_242), signed = true, color = LotwiseTheme.prices.up)
                Changes()
                Card { Column(Modifier.padding(LotwiseTheme.spacing.small)) { Changes() } }
                Flash(LotwiseTheme.prices.flashUp)
                Flash(LotwiseTheme.prices.flashDown)
                Row(horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.medium)) {
                    ShownIcon(R.drawable.ic_arrow_back)
                    ShownIcon(R.drawable.ic_star_empty)
                    ShownIcon(R.drawable.ic_star_full)
                }
            }
        }
    }

    @Test
    fun `loading`() = captureScreen("loading") { LoadingState() }

    @Test
    fun `empty`() = captureScreen("empty") {
        EmptyState(
            title = "Your watchlist is empty",
            message = "Tap the star of a stock to add it here.",
            actionLabel = "Show all stocks",
        )
    }

    @Test
    fun `error`() = captureScreen("error") {
        ErrorState(
            title = "No connection to the exchange",
            message = "The app tries again by itself.",
            actionLabel = "Try again now",
        )
    }

    @Composable
    private fun Changes() {
        ChangeText(rise)
        ChangeText(fall)
        ChangeText(PriceChange(last = Price(1_000), reference = Price(1_000)))
    }

    /** The strongest moment of a flash, which a picture of [PriceFlash] itself would not hit. */
    @Composable
    private fun Flash(color: Color) {
        FlowRow(
            modifier = Modifier.background(color).padding(LotwiseTheme.spacing.extraSmall),
            horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small),
        ) {
            Text(Price(1_005).formatPlain())
            ChangeText(rise)
            ChangeText(fall)
        }
    }

    @Composable
    private fun ShownIcon(@DrawableRes icon: Int) =
        Icon(painterResource(icon), contentDescription = null)
}
