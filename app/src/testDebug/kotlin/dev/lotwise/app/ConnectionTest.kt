package dev.lotwise.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.components.SingletonComponent
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.OrderAnswer
import dev.lotwise.core.data.OrderRepository
import dev.lotwise.core.exchange.FaultControl
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.formatTime
import java.time.ZoneId
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A link that drops, and the menu "Connection" of the debug version, with the real exchange. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class ConnectionTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    internal interface Graph {
        fun market(): MarketRepository
        fun orders(): OrderRepository
        fun faults(): FaultControl
    }

    private val app by lazy {
        EntryPoints.get(ApplicationProvider.getApplicationContext(), Graph::class.java)
    }

    @After
    fun end() = endTheApp()

    @Test
    fun `the menu loses a reply and drops the link of the app`() = appTest(PHONE) {
        val quote = app.market().quotes.first { it.value != null }.value!!.getValue(STOCK)
        tab("Portfolio").performClick()

        choose("Lose the next reply")
        val draft = OrderDraft.New(STOCK, Side.Buy, quote.price.value, Lots(1))
        assertEquals(OrderAnswer.Unknown, app.orders().place(ClientOrderId("1"), draft))

        app.market().quotes.first { it.downSince == null }
        choose("Drop for 1 minute")
        app.market().quotes.first { it.downSince != null }
    }

    @Test
    fun `without a link, one banner on every tab has the time of the last prices`() =
        appTest(SMALLEST_WIDE) {
            await(isRow("AMBRV")).performClick()
            app.faults().dropLink(1.hours)
            val since = app.market().quotes.first { it.downSince != null }.downSince!!
            val time = since.formatTime(ZoneId.systemDefault())
            val notice = await(hasText("No connection. Prices are from $time."))
            notice.assertIsDisplayed()
            // Market is the last one, and there the stock is still open beside the list.
            for (tab in listOf("Orders", "Portfolio", "Market")) {
                tab(tab).performClick()
                notice.assertIsDisplayed()
            }
        }

    @Test
    fun `without a link, a banner is there and a ticket cannot be sent, until the link is back`() =
        appTest(PHONE) {
            await(isRow("AMBRV")).performClick()
            await(hasText("Buy")).performClick()
            await(hasText("Buy 1 lot") and isEnabled())

            val signs = listOf(
                IS_NOTICE,
                hasText("Buy 1 lot") and isNotEnabled(),
                hasText("No connection to the exchange. You can place the order when it is back."),
            )
            waitUntil(timeoutMillis = LONG) {
                // Again and again, so that the link cannot be back before all of them are seen.
                app.faults().dropLink(2.seconds)
                signs.all { onAllNodes(it).fetchSemanticsNodes().size == 1 }
            }
            await(hasText("Buy 1 lot") and isEnabled())
            signs.forEach { waitUntilDoesNotExist(it, LONG) }
        }

    @Test
    fun `without a link and without any price, there is no banner`() {
        app.faults().dropLink(1.hours)
        appTest(PHONE) {
            await(hasText("No connection to the exchange"))
            for (tab in TABS) {
                tab(tab).performClick()
                notice().assertDoesNotExist()
            }
        }
    }

    private fun AppTest.choose(item: String) {
        onNodeWithText("Connection").performClick()
        onNodeWithText(item).performClick()
        waitForIdle()
    }

    private companion object {
        val STOCK = StockCode("MZNKO")
    }
}
