package dev.lotwise.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import dev.lotwise.core.data.ExchangeSeed
import dev.lotwise.core.exchange.ExchangeClient
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.exchange.LinkState
import javax.inject.Inject
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The journey of SPEC.md §9 on the real app. Only the seed and the clock are not the real ones.
 *
 * With one seed, the market makes the same steps in every run. But it makes them in real time, so
 * each tap can meet another price. The test only waits for what must come at any price.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@UninstallModules(AppModule::class)
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class WholeJourneyTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    /** It stands still, so a link that is dropped for a minute is down until the test goes on. */
    @Volatile
    private var now = Instant.parse("2026-12-31T03:00:00Z")

    @BindValue
    val clock: Clock = object : Clock {
        override fun now() = this@WholeJourneyTest.now
    }

    @BindValue
    @ExchangeSeed
    val seed: Long = 31

    @BindValue
    val faults: FaultControl = AppModule.faults(clock)

    @BindValue
    @AppScope
    val scope: CoroutineScope = AppModule.scope()

    @Inject
    lateinit var exchange: ExchangeClient

    @Before
    fun inject() = hilt.inject()

    @After
    fun end() = endTheApp()

    @Test
    fun `a sell whose reply is lost is checked with the exchange, and it counts once`() =
        appTest(PHONE) {
            await(isRow(STOCK)).performClick()
            // Nobody asks for more or pays less, so an order with this price fills at any price.
            val upperLimit = limit("Upper limit")
            val lowerLimit = limit("Lower limit")
            onNodeWithText("Buy").performClick()
            await(field("Price")).performTextReplacement(upperLimit)
            placeOrder("Buy", lots = 9)
            await(hasText("No open orders"))
            tab("History").performClick()
            await(isOrder("Buy 9 lots", "9 lots filled, Filled"))
            tab("Portfolio").performClick()
            await(isPosition(lots = 9))

            // The stock is still open there.
            tab("Market").performClick()
            onNodeWithText("Sell").performClick()
            await(field("Price")).performTextReplacement(lowerLimit)
            coroutineScope {
                launch(Dispatchers.Unconfined) { keepDownAfterDrop() }
                faults.loseNextReply()
                placeOrder("Sell", lots = 3)
                await(isOrder("Sell 3 lots", "Checking with the exchange"))
            }

            now += DROP
            await(hasText("No open orders"))
            tab("History").performClick()
            await(isOrder("Sell 3 lots", "3 lots filled, Filled"))
            tab("Portfolio").performClick()
            await(isPosition(lots = 6))
            // Last, because a second sell could come a moment after the first one is there.
            tab("Orders").performClick()
            onAllNodes(hasContentDescription("Sell ", substring = true)).assertCountEquals(1)
            tab("Open").performClick()
            await(hasText("No open orders"))
        }

    /**
     * Waits for the lost reply, and then the app cannot connect again until [now] moves. The app
     * waits only about a second before it tries, and a slow computer needs longer to draw Orders.
     *
     * It has to run in [Dispatchers.Unconfined]. Then it goes on in the thread of the app that sees
     * the drop, and that thread can only connect again after it.
     */
    private suspend fun keepDownAfterDrop() {
        exchange.link.first { it == LinkState.Down }
        faults.dropLink(DROP)
    }

    /** One of the daily limits, as the open stock shows it, without the dot in it. */
    private fun AppTest.limit(label: String): String = await(hasText(label)).fetchSemanticsNode()
        .config[SemanticsProperties.Text].last().text.filter(Char::isDigit)

    private fun isOrder(order: String, state: String): SemanticsMatcher =
        hasContentDescription("$order of $STOCK at ", substring = true) and
            hasContentDescription(" rupiah, $state, ", substring = true)

    private fun isPosition(lots: Int) =
        isRow(STOCK) and hasContentDescription(", $lots lots at ", substring = true)

    private companion object {
        const val STOCK = "AMBRV"

        val DROP = 1.minutes
    }
}
