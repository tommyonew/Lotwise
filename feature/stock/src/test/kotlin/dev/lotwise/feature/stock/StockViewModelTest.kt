package dev.lotwise.feature.stock

import app.cash.turbine.test
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.ui.PriceChange
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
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
class StockViewModelTest {
    private val repository = market()

    @Before
    fun setMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `it is loading until the stock comes, and then follows it`() = runTest {
        viewModel().uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())

            repository.setStock(CACAO, stockQuote(64))
            runCurrent()
            expectNoEvents()

            repository.setStock(
                code = BANKA,
                quote = StockQuote(
                    price = Price(1_005),
                    reference = Price(1_000),
                    open = Price(1_010),
                    high = Price(1_030),
                    low = Price(990),
                    value = Rupiah(0),
                ),
                bids = levels(1_000 to 120, 995 to 340),
                offers = levels(1_005 to 80),
            )
            val header = StockHeader(
                code = BANKA,
                name = "Banka Company",
                change = PriceChange(last = Price(1_005), reference = Price(1_000)),
                open = Price(1_010),
                high = Price(1_030),
                low = Price(990),
            )
            val book = book(bids = listOf(1_000 to 120, 995 to 340), offers = listOf(1_005 to 80))
            val first = awaitItem() as StockUiState.Loaded
            assertEquals(header, first.header)
            assertEquals(book, first.book)

            repository.setStock(BANKA, stockQuote(1_010, reference = 1_000))
            val next = awaitItem() as StockUiState.Loaded
            assertEquals(Price(1_010), next.header.change.last)
            assertEquals(book(), next.book)
        }
    }

    @Test
    fun `it has the best five levels of each side`() = runTest {
        repository.setStock(
            code = BANKA,
            bids = levels(1_000 to 1, 995 to 2, 990 to 3, 985 to 4, 980 to 5, 975 to 6),
            offers = levels(
                1_005 to 7,
                1_010 to 8,
                1_015 to 9,
                1_020 to 10,
                1_025 to 11,
                1_030 to 12,
            ),
        )

        viewModel().uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())
            assertEquals(
                book(
                    bids = listOf(1_000 to 1, 995 to 2, 990 to 3, 985 to 4, 980 to 5),
                    offers = listOf(1_005 to 7, 1_010 to 8, 1_015 to 9, 1_020 to 10, 1_025 to 11),
                ),
                (awaitItem() as StockUiState.Loaded).book,
            )
        }
    }

    // The clock of the phone can be set back, so a time says nothing about the order.
    @Test
    fun `the trades keep the order of the repository, whatever their times are`() = runTest {
        repository.setStock(
            code = BANKA,
            trades = listOf(
                trade(4, price = 1_010, second = 20),
                trade(3, second = 50),
                trade(2, second = 50),
                trade(1, second = 30),
            ),
        )

        viewModel().uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())
            assertEquals(
                listOf(
                    Trade(4, Price(1_010), Lots(4), TRADING_TIME + 20.seconds),
                    Trade(3, Price(1_005), Lots(3), TRADING_TIME + 50.seconds),
                    Trade(2, Price(1_005), Lots(2), TRADING_TIME + 50.seconds),
                    Trade(1, Price(1_005), Lots(1), TRADING_TIME + 30.seconds),
                ),
                (awaitItem() as StockUiState.Loaded).trades,
            )
        }
    }

    @Test
    fun `it has the last 100 trades`() = runTest {
        repository.setStock(BANKA, trades = trades(1..102))

        viewModel().uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())
            val shown = (awaitItem() as StockUiState.Loaded).trades.map { it.number }
            assertEquals((102L downTo 3L).toList(), shown)
        }
    }

    @Test
    fun `it has the last 60 candles, and does not wait for them`() = runTest {
        repository.setStock(BANKA)

        viewModel().uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())
            assertEquals(emptyList<Candle>(), (awaitItem() as StockUiState.Loaded).candles)

            val newest = candle(62, open = 1_000, high = 1_030, low = 990, close = 1_010, lots = 7)
            repository.setCandles(BANKA, (1..61).map { candle(it) } + newest)
            val candles = (awaitItem() as StockUiState.Loaded).candles
            assertEquals(60, candles.size)
            assertEquals(TRADING_TIME + 30.seconds, candles.first().start)
            assertEquals(
                Candle(
                    start = TRADING_TIME + 620.seconds,
                    open = Price(1_000),
                    high = Price(1_030),
                    low = Price(990),
                    close = Price(1_010),
                    lots = Lots(7),
                ),
                candles.last(),
            )
        }
    }

    // Otherwise the chart would be empty for a moment whenever the user comes back to the app.
    @Test
    fun `after a long time without the screen, the last candles are still there`() = runTest {
        repository.setStock(BANKA)
        repository.setCandles(BANKA, listOf(candle(1)))
        val viewModel = viewModel()
        viewModel.uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())
            runCurrent()
            assertEquals(1, (expectMostRecentItem() as StockUiState.Loaded).candles.size)
        }
        advanceTimeBy(1.minutes)

        viewModel.uiState.test {
            assertEquals(1, (awaitItem() as StockUiState.Loaded).candles.size)
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `without a price, a lost connection is shown until the stock comes`() = runTest {
        repository.downSince.value = Instant.fromEpochSeconds(0)

        viewModel().uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())
            assertEquals(StockUiState.NoConnection, awaitItem())

            repository.downSince.value = null
            assertEquals(StockUiState.Loading, awaitItem())

            repository.setStock(BANKA)
            assertEquals(Price(1_005), (awaitItem() as StockUiState.Loaded).header.change.last)
        }
    }

    @Test
    fun `with a price, a lost connection only makes it old until the new ones come`() = runTest {
        repository.setStock(BANKA)
        repository.setCandles(BANKA, listOf(candle(1)))

        viewModel().uiState.test {
            assertEquals(StockUiState.Loading, awaitItem())
            runCurrent()
            val loaded = expectMostRecentItem() as StockUiState.Loaded
            assertEquals(Price(1_005), loaded.header.change.last)
            assertEquals(1, loaded.candles.size)

            repository.downSince.value = Instant.fromEpochSeconds(0)
            assertEquals(loaded.copy(isStale = true), awaitItem())

            repository.downSince.value = null
            assertEquals(loaded, awaitItem())
        }
    }

    // The connection to the exchange is open as long as somebody collects the stock.
    @Test
    fun `it follows the stock for 5 seconds after the screen has gone, so a rotation is no gap`() =
        runTest {
            val watchers = repository.downSince.subscriptionCount
            repository.setStock(BANKA)
            viewModel().uiState.test {
                assertEquals(StockUiState.Loading, awaitItem())
                assertEquals(Price(1_005), (awaitItem() as StockUiState.Loaded).header.change.last)
            }

            advanceTimeBy(5.seconds - 1.milliseconds)
            assertEquals(1, watchers.value)

            advanceTimeBy(2.milliseconds)
            assertEquals(0, watchers.value)
        }

    private fun viewModel() = StockViewModel(BANKA.value, repository)

    private fun book(
        bids: List<Pair<Int, Int>> = persistentListOf(),
        offers: List<Pair<Int, Int>> = persistentListOf(),
    ) = OrderBook(bids.toBookLevels(), offers.toBookLevels())

    private fun List<Pair<Int, Int>>.toBookLevels() =
        map { (price, lots) -> BookLevel(Price(price), Lots(lots)) }.toImmutableList()
}
