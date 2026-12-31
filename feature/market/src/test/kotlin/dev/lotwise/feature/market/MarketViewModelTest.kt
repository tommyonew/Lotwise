package dev.lotwise.feature.market

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.MarketRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.PriceChange
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MarketViewModelTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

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

    @Test
    fun `it is loading until a quote comes, and then has the stocks with a quote by code`() =
        runTest {
            viewModel().uiState.test {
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

        viewModel().uiState.test {
            assertEquals(MarketUiState.Loading, awaitItem())
            assertEquals(MarketUiState.NoConnection, awaitItem())

            repository.downSince.value = null
            assertEquals(MarketUiState.Loading, awaitItem())

            repository.setPrice("BANKA", 1_005)
            assertEquals(loaded(banka), awaitItem())
        }
    }

    @Test
    fun `with prices, a lost connection makes them old until the new ones come`() = runTest {
        repository.setPrice("BANKA", 1_005)

        viewModel().uiState.test {
            assertEquals(MarketUiState.Loading, awaitItem())
            assertEquals(loaded(banka), awaitItem())

            repository.downSince.value = Instant.fromEpochSeconds(0)
            assertEquals(loaded(banka).copy(isStale = true), awaitItem())

            repository.downSince.value = null
            assertEquals(loaded(banka), awaitItem())
        }
    }

    // The connection to the exchange is open as long as somebody collects the quotes.
    @Test
    fun `it follows the market for 5 seconds after the screen has gone, so a rotation is no gap`() =
        runTest {
            val watchers = repository.downSince.subscriptionCount
            repository.setPrice("BANKA", 1_005)
            viewModel().uiState.test {
                assertEquals(MarketUiState.Loading, awaitItem())
                assertEquals(loaded(banka), awaitItem())
            }

            advanceTimeBy(5.seconds - 1.milliseconds)
            assertEquals(1, watchers.value)

            advanceTimeBy(2.milliseconds)
            assertEquals(0, watchers.value)
        }

    @Test
    fun `the list waits for the watchlist, but a lost connection does not`() {
        val stored = CompletableDeferred<ImmutableSet<StockCode>>()
        val slow = object : MarketRepository by repository {
            override val watchlist = flow { emit(stored.await()) }
        }
        repository.downSince.value = Instant.fromEpochSeconds(0)
        marketTest(viewModel(slow)) {
            assertEquals(MarketUiState.NoConnection, state)

            repository.downSince.value = null
            repository.setPrice("BANKA", 1_005)
            assertEquals(MarketUiState.Loading, state)

            stored.complete(persistentSetOf(StockCode("BANKA")))
            assertEquals(loaded(banka.copy(isInWatchlist = true)), state)
        }
    }

    // Loading takes the list off the screen, and with it the place to which it was scrolled.
    @Test
    fun `the list is not loading again when the user comes back from a stock`() = runTest {
        repository.setPrice("BANKA", 1_005)
        repository.setStars("BANKA")
        val stored = object : MarketRepository by repository {
            override val watchlist = repository.watchlist.onStart { delay(10.milliseconds) }
        }
        val viewModel = viewModel(stored)
        val list = loaded(banka.copy(isInWatchlist = true))
        viewModel.uiState.test {
            assertEquals(MarketUiState.Loading, awaitItem())
            assertEquals(list, awaitItem())
        }
        advanceTimeBy(6.seconds)

        viewModel.uiState.test {
            assertEquals(list, awaitItem())
            advanceTimeBy(11.milliseconds)
            expectNoEvents()
        }
    }

    @Test
    fun `a star adds the stock to the watchlist and removes it again`() {
        repository.setPrice("AGRIX", 995)
        repository.setPrice("BANKA", 1_005)
        marketTest(viewModel()) {
            assertEquals(loaded(agrix, banka), state)

            viewModel.setStar(StockCode("BANKA"), isInWatchlist = true)
            assertEquals(loaded(agrix, banka.copy(isInWatchlist = true)), state)
            assertEquals(setOf(StockCode("BANKA")), repository.watchlist.value)

            viewModel.setStar(StockCode("BANKA"), isInWatchlist = false)
            assertEquals(loaded(agrix, banka), state)
            assertEquals(emptySet<StockCode>(), repository.watchlist.value)
        }
    }

    @Test
    fun `the last of several quick taps wins, and the star waits for the repository`() {
        val isStored = CompletableDeferred<Unit>()
        val slow = object : MarketRepository by repository {
            override suspend fun addToWatchlist(code: StockCode) {
                isStored.await()
                repository.addToWatchlist(code)
            }
        }
        repository.setPrice("BANKA", 1_005)
        marketTest(viewModel(slow)) {
            assertEquals(loaded(banka), state)

            viewModel.setStar(StockCode("BANKA"), isInWatchlist = true)
            assertEquals(loaded(banka), state)
            viewModel.setStar(StockCode("BANKA"), isInWatchlist = false)
            assertEquals(loaded(banka), state)

            isStored.complete(Unit)
            assertEquals(loaded(banka), state)
            assertEquals(emptySet<StockCode>(), repository.watchlist.value)
        }
    }

    private fun viewModel(repository: MarketRepository = this.repository) =
        MarketViewModel(SavedStateHandle(), repository)

    private fun loaded(vararg rows: MarketRow) =
        MarketUiState.Loaded(view = MarketView(), rows = persistentListOf(*rows))

    private fun row(code: String, name: String, price: Int, reference: Int) = MarketRow(
        code = StockCode(code),
        name = name,
        change = PriceChange(Price(price), Price(reference)),
        isInWatchlist = false,
    )
}
