package dev.lotwise.feature.portfolio

import app.cash.turbine.test
import dev.lotwise.core.data.FakeOrderRepository
import dev.lotwise.core.model.Account
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.feature.portfolio.PortfolioUiState.Loaded
import dev.lotwise.feature.portfolio.PortfolioUiState.Loading
import kotlin.time.Instant
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The amounts of the account come from the calculation at [setTradedAccount]. */
@OptIn(ExperimentalCoroutinesApi::class)
class PortfolioViewModelTest {
    private val orders = FakeOrderRepository()
    private val market = market()

    @Before
    fun setMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `all figures fit the account and the last prices, and follow a new price`() = runTest {
        orders.setTradedAccount()
        market.setPrices()

        viewModel().uiState.test {
            assertEquals(Loading, awaitItem())
            // BANKA: 7 lots × 105,000 = 735,000, minus the basis 699,648.
            val banka = row(BANKA, "Banka Company", 7, worth(1_050, 735_000, 35_352))
            // CACAO: 20 lots × 6,000 = 120,000, minus the basis 128,192.
            val cacao = row(CACAO, "Cacao Traders", 20, worth(60, 120_000, -8_192))
            // DAGAT: 5 lots × 133,500, which is its basis.
            val dagat = row(DAGAT, "Dagat Shipping", 5, worth(1_335, 667_500, 0))
            val first = Loaded(
                // The cash 98,534,983 + 735,000 + 120,000 + 667,500
                totalValue = Rupiah(100_057_483),
                availableCash = Rupiah(97_633_633),
                heldCash = Rupiah(901_350),
                realisedProfit = Rupiah(30_323),
                // 35,352 − 8,192
                unrealisedProfit = Rupiah(27_160),
                positions = persistentListOf(banka, cacao, dagat),
            )
            assertEquals(first, awaitItem())

            // 5 rupiah more for each of the 700 shares.
            market.setPrice(BANKA, 1_055)
            val newBanka = banka.copy(worth = worth(1_055, 738_500, 38_852))
            val second = first.copy(
                totalValue = Rupiah(100_060_983),
                unrealisedProfit = Rupiah(30_660),
                positions = persistentListOf(newBanka, cacao, dagat),
            )
            assertEquals(second, awaitItem())

            listOf(first, second).forEach {
                val profits = it.realisedProfit + it.unrealisedProfit!!
                assertEquals(it.totalValue, Account.STARTING_CASH + profits)
            }
        }
    }

    @Test
    fun `it is loading until the account and the prices are there`() = runTest {
        viewModel().uiState.test {
            assertEquals(Loading, awaitItem())
            orders.setTradedAccount()
            runCurrent()
            expectNoEvents()

            market.setPrices()
            assertEquals(Rupiah(100_057_483), (awaitItem() as Loaded).totalValue)
        }
    }

    @Test
    fun `without a price, only the cash and the realised profit are known`() = runTest {
        orders.setTradedAccount()
        market.downSince.value = Instant.fromEpochSeconds(0)

        viewModel().uiState.test {
            assertEquals(Loading, awaitItem())
            val rows = persistentListOf(
                row(BANKA, "Banka Company", 7, worth = null),
                row(CACAO, "Cacao Traders", 20, worth = null),
                row(DAGAT, "Dagat Shipping", 5, worth = null),
            )
            val unknown = Loaded(
                totalValue = null,
                availableCash = Rupiah(97_633_633),
                heldCash = Rupiah(901_350),
                realisedProfit = Rupiah(30_323),
                unrealisedProfit = null,
                positions = rows,
            )
            assertEquals(unknown, awaitItem())

            // A sum without one of the positions would be wrong.
            market.setPrice(DAGAT, 1_335)
            val dagat = rows[2].copy(worth = worth(1_335, 667_500, 0))
            val oneKnown = unknown.copy(
                positions = persistentListOf(rows[0], rows[1], dagat),
                isStale = true,
            )
            assertEquals(oneKnown, awaitItem())

            // All prices are there. They stay although the link is still down.
            market.setPrices()
            assertEquals(Rupiah(100_057_483), (awaitItem() as Loaded).totalValue)
        }
    }

    @Test
    fun `a lost connection makes everything old that comes from a price`() = runTest {
        orders.setTradedAccount()
        market.setPrices()

        viewModel().uiState.test {
            assertEquals(Loading, awaitItem())
            val live = awaitItem() as Loaded
            assertEquals(false, live.isStale)

            market.downSince.value = Instant.fromEpochSeconds(0)
            assertEquals(live.copy(isStale = true), awaitItem())

            market.downSince.value = null
            assertEquals(live, awaitItem())
        }
    }

    // The total value is then only cash, and no price can change it.
    @Test
    fun `without a position, a lost connection makes nothing old`() = runTest {
        orders.setOrders(emptyList())
        market.setPrices()

        viewModel().uiState.test {
            assertEquals(Loading, awaitItem())
            assertEquals(false, (awaitItem() as Loaded).isStale)

            market.downSince.value = Instant.fromEpochSeconds(0)
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `without a position, no price is needed`() = runTest {
        orders.set(TestOrder(BANKA, Side.Buy, price = 900, lots = 10))
        market.downSince.value = Instant.fromEpochSeconds(0)

        viewModel().uiState.test {
            assertEquals(Loading, awaitItem())
            val expected = Loaded(
                totalValue = Rupiah(100_000_000),
                // 100,000,000 − 901,350
                availableCash = Rupiah(99_098_650),
                heldCash = Rupiah(901_350),
                realisedProfit = Rupiah(0),
                unrealisedProfit = Rupiah(0),
                positions = persistentListOf(),
            )
            assertEquals(expected, awaitItem())
        }
    }

    private fun viewModel() = PortfolioViewModel(orders, market)

    private fun row(code: StockCode, name: String, lots: Int, worth: Worth?) =
        PositionRow(code, name, Lots(lots), worth)

    private fun worth(lastPrice: Int, value: Long, profit: Long) =
        Worth(Price(lastPrice), Rupiah(value), Rupiah(profit))
}
