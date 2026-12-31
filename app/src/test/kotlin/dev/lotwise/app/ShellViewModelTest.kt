package dev.lotwise.app

import app.cash.turbine.test
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.StockCode
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest {
    private val market = FakeMarketRepository()

    private val viewModel by lazy { ShellViewModel(market) }

    @Before
    fun setMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `it has the time of the last prices from every drop to the reconnect`() = runTest {
        market.setQuote(AAAAA, stockQuote(1_000))
        viewModel.uiState.test {
            assertEquals(ShellUiState(), awaitItem())
            for (drop in listOf(DROP, LATER_DROP)) {
                market.downSince.value = drop
                assertEquals(ShellUiState(pricesFrom = drop), awaitItem())
                market.downSince.value = null
                assertEquals(ShellUiState(), awaitItem())
            }
        }
    }

    @Test
    fun `without any price, a link that is down changes nothing`() = runTest {
        market.downSince.value = DROP
        viewModel.uiState.test {
            assertEquals(ShellUiState(), awaitItem())
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `an old time is there for a new activity, but not after longer in the background`() =
        runTest {
            market.setQuote(AAAAA, stockQuote(1_000))
            market.downSince.value = DROP
            viewModel.uiState.test {
                assertEquals(ShellUiState(), awaitItem())
                assertEquals(ShellUiState(pricesFrom = DROP), awaitItem())
            }
            advanceTimeBy(4.seconds)
            assertEquals(ShellUiState(pricesFrom = DROP), viewModel.uiState.value)
            advanceTimeBy(2.seconds)
            // The app starts with this when it comes back. The link can be up again by then.
            assertEquals(ShellUiState(), viewModel.uiState.value)
        }

    private companion object {
        val AAAAA = StockCode("AAAAA")
        val DROP = Instant.parse("2026-12-28T07:03:09Z")
        val LATER_DROP = Instant.parse("2026-12-28T07:05:00Z")
    }
}
