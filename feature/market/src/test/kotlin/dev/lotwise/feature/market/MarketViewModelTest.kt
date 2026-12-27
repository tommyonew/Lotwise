package dev.lotwise.feature.market

import app.cash.turbine.test
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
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
class MarketViewModelTest {
    // As in the real repository, the stocks do not come in the order of their codes.
    private val repository = FakeMarketRepository(
        persistentListOf(
            stockInfo("CACAO", "Cacao Traders"),
            stockInfo("AGRIX", "Agrix Farms"),
            stockInfo("BANKA", "Banka Company"),
        ),
    )
    private val cacao = row("CACAO", "Cacao Traders", price = 64, reference = 60)
    private val agrix = row("AGRIX", "Agrix Farms", price = 995, reference = 1_000)
    private val banka = row("BANKA", "Banka Company", price = 1_005, reference = 1_000)

    @Before
    fun setMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `it is loading until a quote comes, and then has the stocks with a quote by code`() =
        runTest {
            MarketViewModel(repository).uiState.test {
                assertEquals(MarketUiState.Loading, awaitItem())

                repository.setPrice("CACAO", 64, reference = 60)
                assertEquals(loaded(cacao), awaitItem())

                repository.setPrice("BANKA", 1_005)
                assertEquals(loaded(banka, cacao), awaitItem())

                repository.setPrice("AGRIX", 995)
                assertEquals(loaded(agrix, banka, cacao), awaitItem())
            }
        }

    @Test
    fun `without a price, a lost connection is shown until the first quote comes`() = runTest {
        repository.downSince.value = Instant.fromEpochSeconds(0)

        MarketViewModel(repository).uiState.test {
            assertEquals(MarketUiState.Loading, awaitItem())
            assertEquals(MarketUiState.NoConnection, awaitItem())

            repository.downSince.value = null
            assertEquals(MarketUiState.Loading, awaitItem())

            repository.setPrice("BANKA", 1_005)
            assertEquals(loaded(banka), awaitItem())
        }
    }

    @Test
    fun `with prices, a lost connection changes nothing`() = runTest {
        repository.setPrice("BANKA", 1_005)

        MarketViewModel(repository).uiState.test {
            assertEquals(MarketUiState.Loading, awaitItem())
            assertEquals(loaded(banka), awaitItem())

            repository.downSince.value = Instant.fromEpochSeconds(0)
            runCurrent()
            expectNoEvents()
        }
    }

    // The connection to the exchange is open as long as somebody collects the quotes.
    @Test
    fun `it follows the market for 5 seconds after the screen has gone, so a rotation is no gap`() =
        runTest {
            val watchers = repository.downSince.subscriptionCount
            repository.setPrice("BANKA", 1_005)
            MarketViewModel(repository).uiState.test {
                assertEquals(MarketUiState.Loading, awaitItem())
                assertEquals(loaded(banka), awaitItem())
            }

            advanceTimeBy(5.seconds - 1.milliseconds)
            assertEquals(1, watchers.value)

            advanceTimeBy(2.milliseconds)
            assertEquals(0, watchers.value)
        }

    private fun loaded(vararg rows: MarketRow) = MarketUiState.Loaded(persistentListOf(*rows))

    private fun row(code: String, name: String, price: Int, reference: Int) =
        MarketRow(StockCode(code), name, PriceChange(Price(price), Price(reference)))
}
