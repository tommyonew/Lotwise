package dev.lotwise.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.model.Price
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The background behind a price, frame by frame. */
@RunWith(AndroidJUnit4::class)
class PriceFlashTest {
    /** Android sets it to 0 when the user removes animations. */
    private var animationScale = 1f

    @get:Rule
    val compose = createComposeRule(
        ComposeUiTestConfig(
            effectContext = object : MotionDurationScale {
                override val scaleFactor get() = animationScale
            },
        ),
    )

    private var price by mutableStateOf(Price(1_000))
    private var surface = Color.Unspecified
    private lateinit var prices: PriceColors

    @Before
    fun stopTheClock() {
        compose.mainClock.autoAdvance = false
    }

    @Test
    fun `the first price does not flash`() {
        show()

        assertEquals(setOf(surface), backgroundsOfOneSecond().toSet())
    }

    @Test
    fun `a higher price flashes in the colour for up and fades within a second`() {
        show()
        backgroundsOfOneSecond()

        price = Price(1_005)

        val backgrounds = backgroundsOfOneSecond()
        assertTrue("$backgrounds", prices.flashUp in backgrounds)
        assertEquals(surface, backgrounds.last())
    }

    @Test
    fun `a lower price flashes in the colour for down, also during a flash`() {
        show()
        backgroundsOfOneSecond()
        price = Price(1_005)
        backgrounds(frames = 6)

        price = Price(1_000)

        val backgrounds = backgroundsOfOneSecond()
        assertTrue("$backgrounds", prices.flashDown in backgrounds)
        assertEquals(surface, backgrounds.last())
    }

    @Test
    fun `nothing flashes when the user has removed animations`() {
        animationScale = 0f
        show()
        backgroundsOfOneSecond()

        price = Price(1_005)

        assertEquals(setOf(surface), backgroundsOfOneSecond().toSet())
    }

    private fun show() = compose.setContent {
        LotwiseTheme {
            surface = MaterialTheme.colorScheme.surface
            prices = LotwiseTheme.prices
            Surface { PriceFlash(price) { Box(Modifier.size(20.dp)) } }
        }
    }

    private fun backgroundsOfOneSecond() = backgrounds(frames = 63)

    private fun backgrounds(frames: Int): List<Color> = List(frames) {
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().captureToImage().toPixelMap()[10, 10]
    }
}
