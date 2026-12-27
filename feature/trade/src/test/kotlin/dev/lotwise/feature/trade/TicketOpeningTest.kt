package dev.lotwise.feature.trade

import android.os.Bundle
import android.os.Parcel
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.ui.LotwiseTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** How the ticket gets its view model from Hilt, the first time and after that. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h1600dp-xhdpi")
class TicketOpeningTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val market = market().apply {
        setPrice(1_000)
        setQuote(CACAO, stockQuote(64))
    }
    private val orders = FakeOrderRepository().apply { setOrders(emptyList()) }

    private var code by mutableStateOf(BANKA)
    private var side by mutableStateOf(Side.Sell)
    private var price by mutableStateOf<Price?>(Price(990))

    @Test
    fun `it opens with the given stock, side and price`() {
        launch()

        assertTicket("BANKA", "Sell", price = "990", lots = "1")
    }

    @Test
    fun `without a price it opens with the last one`() {
        price = null
        launch()

        assertTicket("BANKA", "Sell", price = "1.000", lots = "1")
    }

    @Test
    fun `other values in the same place are another ticket`() {
        launch()
        compose.field("Lots").performTextReplacement("7")

        price = Price(995)
        assertTicket("BANKA", "Sell", price = "995", lots = "1")
        side = Side.Buy
        assertTicket("BANKA", "Buy", price = "995", lots = "1")
        code = CACAO
        price = null
        assertTicket("CACAO", "Buy", price = "64", lots = "1")
    }

    @Test
    fun `a half-filled ticket survives a new activity, also in a new process`() {
        val first = launch()
        compose.onNodeWithText("Buy").performClick()
        compose.field("Price").performTextReplacement("")
        compose.field("Lots").performTextReplacement("1250")
        assertTicket("BANKA", "Buy", price = "", lots = "1.250")

        launch(savedState = first.end())
        assertTicket("BANKA", "Buy", price = "", lots = "1.250")
    }

    private fun launch(savedState: Bundle? = null): ActivityController<ComponentActivity> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).create(savedState)
        val activity = controller.get()
        val view = ComposeView(activity)
        view.setContent {
            val context = LocalContext.current
            val hilt = remember { HiltActivity(context, market, orders) }
            CompositionLocalProvider(LocalContext provides hilt) {
                LotwiseTheme { Surface { OrderTicket(code, side, price, onPlaced = {}) } }
            }
        }
        activity.setContentView(view)
        return controller.start().postCreate(savedState).resume().visible()
    }

    /** Ends the activity, and returns what the system keeps of it, as another process reads it. */
    private fun ActivityController<ComponentActivity>.end(): Bundle {
        val saved = Bundle()
        pause().stop().saveInstanceState(saved).destroy()
        val parcel = Parcel.obtain()
        parcel.writeBundle(saved)
        parcel.setDataPosition(0)
        return checkNotNull(parcel.readBundle(ComponentActivity::class.java.classLoader))
    }

    private fun assertTicket(code: String, side: String, price: String, lots: String) {
        compose.onNodeWithText(code).assertIsDisplayed()
        compose.onNodeWithText(side).assertIsSelected()
        compose.field("Price").assertShows(price)
        compose.field("Lots").assertShows(lots)
    }
}
