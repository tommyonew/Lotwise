package dev.lotwise.feature.stock

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What happens on the screen, frame by frame, when the price or the stock changes. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h400dp-notnight-xhdpi")
class StockChangeTest {
    @get:Rule
    val compose = createComposeRule()

    private val market = market()
    private var code by mutableStateOf(BANKA)
    private lateinit var prices: PriceColors

    @Test
    fun `a new price flashes`() {
        market.setStock(BANKA, stockQuote(1_000))
        show()

        market.setStock(BANKA, stockQuote(1_005, reference = 1_000))
        advance()

        assertTrue(isFlashing("Rp1.005"))
    }

    // As on a tablet, where the list changes the stock beside it.
    @Test
    fun `another stock shows its own price at once, from the top and without a flash`() {
        market.setStock(BANKA, stockQuote(1_000))
        market.setStock(CACAO, stockQuote(64))
        code = CACAO
        show()
        code = BANKA
        advance()
        compose.onNodeWithText("Rp1.000").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        advance()
        compose.onNodeWithText("BANKA").assertIsNotDisplayed()

        // CACAO has been on the screen before, so its price is known.
        code = CACAO

        repeat(10) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("Rp1.000").assertDoesNotExist()
            compose.onNodeWithText("CACAO").assertIsDisplayed()
            assertFalse("Frame $it", isFlashing("Rp64"))
        }
    }

    /** Shows the stock with the [code], and stops the clock. */
    private fun show() {
        val owner = ownerWithViewModels()
        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                LotwiseTheme {
                    prices = LotwiseTheme.prices
                    Surface { StockScreen(code, onPriceClick = {}, onBuy = {}, onSell = {}) }
                }
            }
        }
        compose.onNodeWithText(code.value).assertIsDisplayed()
        compose.mainClock.autoAdvance = false
    }

    /**
     * It already holds a view model for each stock. The screen finds them there and does not ask
     * Hilt for one, which does not run in this test.
     */
    private fun ownerWithViewModels(): ViewModelStoreOwner {
        val owner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        listOf(BANKA, CACAO).forEach { code ->
            val factory = viewModelFactory {
                initializer { StockViewModel(code.value, market) }
            }
            ViewModelProvider.create(owner, factory)[code.value, StockViewModel::class]
        }
        return owner
    }

    private fun advance() = repeat(10) { compose.mainClock.advanceTimeByFrame() }

    private fun isFlashing(price: String): Boolean {
        val image = compose.onNodeWithText(price).captureToImage()
        val pixels = IntArray(image.width * image.height).also(image::readPixels)
        return pixels.any { it == prices.flashUp.toArgb() || it == prices.flashDown.toArgb() }
    }
}
