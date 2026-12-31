package dev.lotwise.app

import app.cash.turbine.test
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.StockCode
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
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

    private companion object {
        val AAAAA = StockCode("AAAAA")
        val DROP = Instant.parse("2026-12-28T07:03:09Z")
        val LATER_DROP = Instant.parse("2026-12-28T07:05:00Z")
    }
}
