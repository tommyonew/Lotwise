package dev.lotwise.feature.stock

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.PriceColors
import kotlin.time.Instant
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
    @get:Rule(order = 0)
    val timeZone = PhoneTimeZone()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val market = market()
    private var code by mutableStateOf(BANKA)
    private lateinit var prices: PriceColors

    @Test
    fun `a new price flashes`() {
        market.setStock(BANKA, stockQuote(1_000))
        show()

        market.setStock(BANKA, stockQuote(1_005, reference = 1_000))

        // A flash is at its strongest in its first frame, so a few frames are enough to see it.
        val frames = List(10) {
            advanceFrame()
            isFlashing()
        }
        assertTrue("$frames", true in frames)
    }

    @Test
    fun `after a lost connection, a price flashes only when it has changed`() {
        market.setStock(BANKA, stockQuote(1_000))
        show()
        fun framesOfFlash() = List(10) {
            advanceFrame()
            isFlashing()
        }

        market.downSince.value = Instant.fromEpochSeconds(0)
        assertFalse(true in framesOfFlash())
        market.downSince.value = null
        assertFalse(true in framesOfFlash())

        market.downSince.value = Instant.fromEpochSeconds(0)
        assertFalse(true in framesOfFlash())
        market.setStock(BANKA, stockQuote(995, reference = 1_000))
        market.downSince.value = null
        assertTrue(true in framesOfFlash())
    }

    // As on a tablet, where the list changes the stock beside it.
    @Test
    fun `another stock shows its own price at once, from the top and without a flash`() {
        val bids = levels(54 to 1, 53 to 2, 52 to 3, 51 to 4, 50 to 5)
        market.setStock(BANKA, stockQuote(1_000), bids)
        market.setStock(CACAO, stockQuote(64), bids)
        code = CACAO
        show()
        code = BANKA
        repeat(10) { advanceFrame() }
        compose.onNodeWithText("BANKA").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        repeat(10) { advanceFrame() }
        compose.onNodeWithText("BANKA").assertIsNotDisplayed()

        // CACAO has been on the screen before, so its price is known.
        code = CACAO

        repeat(10) {
            advanceFrame()
            compose.onNodeWithText("CACAO").assertIsDisplayed()
            compose.onNodeWithText("Rp64").assertIsDisplayed()
            assertFalse("Frame $it", isFlashing())
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h1300dp")
    fun `the time zone is that of the phone when the stock is opened`() {
        market.setStock(BANKA, trades = trades(1..1))
        market.setStock(CACAO)
        show()
        repeat(10) { advanceFrame() }
        compose.onNodeWithText("10:32:01").assertIsDisplayed()

        code = CACAO
        repeat(10) { advanceFrame() }
        // Two hours east of Jakarta.
        timeZone.set("Asia/Jayapura")
        code = BANKA
        repeat(10) { advanceFrame() }

        compose.onNodeWithText("12:32:01").assertIsDisplayed()
    }

    /** Shows the stock with the [code], and stops the clock. */
    private fun show() {
        compose.setContent {
            val context = LocalContext.current
            val activity = remember { HiltActivity(context, market) }
            CompositionLocalProvider(LocalContext provides activity) {
                LotwiseTheme {
                    prices = LotwiseTheme.prices
                    Surface { StockScreen(code, onPriceClick = {}, onBuy = {}, onSell = {}) }
                }
            }
        }
        compose.onNodeWithText(code.value).assertIsDisplayed()
        compose.mainClock.autoAdvance = false
    }

    /** Compose learns of a new value only when it is idle, which the clock alone does not wait for. */
    private fun advanceFrame() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
    }

    /** Whether a part of the screen has the colour of a flash. */
    private fun isFlashing(): Boolean {
        val image = compose.onRoot().captureToImage()
        val pixels = IntArray(image.width * image.height).also(image::readPixels)
        return pixels.any { it == prices.flashUp.toArgb() || it == prices.flashDown.toArgb() }
    }
}
