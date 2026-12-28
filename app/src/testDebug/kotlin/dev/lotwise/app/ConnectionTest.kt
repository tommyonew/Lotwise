package dev.lotwise.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.OrderDraft
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The menu "Connection" of the debug version, with the real exchange. */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class ConnectionTest {
    @get:Rule
    val hilt = HiltAndroidRule(this)

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    internal interface Repositories {
        fun market(): MarketRepository
        fun orders(): OrderRepository
    }

    @After
    fun end() = endTheApp()

    @Test
    fun `the menu loses a reply and drops the link of the app`() = appTest(PHONE) {
        val app = EntryPoints.get(
            ApplicationProvider.getApplicationContext(),
            Repositories::class.java,
        )
        val quote = app.market().quotes.first { it.value != null }.value!!.getValue(STOCK)
        tab("Portfolio").performClick()

        choose("Lose the next reply")
        val draft = OrderDraft.New(STOCK, Side.Buy, quote.price.value, Lots(1))
        assertEquals(OrderAnswer.Unknown, app.orders().place(ClientOrderId("1"), draft))

        app.market().quotes.first { it.downSince == null }
        choose("Drop for 1 minute")
        app.market().quotes.first { it.downSince != null }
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
