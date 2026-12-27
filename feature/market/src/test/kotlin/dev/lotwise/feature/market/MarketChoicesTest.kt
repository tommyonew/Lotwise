package dev.lotwise.feature.market

import androidx.lifecycle.SavedStateHandle
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.stockInfo
import dev.lotwise.feature.market.MarketSort.Change
import dev.lotwise.feature.market.MarketSort.Code
import dev.lotwise.feature.market.MarketSort.Value
import dev.lotwise.feature.market.MarketTab.All
import dev.lotwise.feature.market.MarketTab.Watchlist
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** What the tab, the search and the sort do to the list. */
class MarketChoicesTest {
    @get:Rule
    val mainDispatcher = MainDispatcherRule()

    // No name has the letters of its code in it.
    private val repository = FakeMarketRepository(
        persistentListOf(
            stockInfo("CACAO", "Sweet Traders"),
            stockInfo("AGRIX", "Golden Farms"),
            stockInfo("DOMZI", "Quick Transport"),
            stockInfo("BANKA", "Union Savings"),
        ),
    )

    @Test
    fun `it starts with all stocks from A to Z`() {
        setPrices("AGRIX", "BANKA", "CACAO", "DOMZI")
        marketTest(viewModel()) {
            assertEquals(MarketView(All, search = "", Code, isDescending = false), list.view)
            assertEquals(listOf("AGRIX", "BANKA", "CACAO", "DOMZI"), codes)
        }
    }

    // Search

    @Test
    fun `it finds a part of the code or of the name, in capital and small letters`() {
        setPrices("AGRIX", "BANKA", "CACAO", "DOMZI")
        marketTest(viewModel()) {
            listOf(
                "GRI" to listOf("AGRIX"),
                "zi" to listOf("DOMZI"),
                "old" to listOf("AGRIX"),
                "UNION" to listOf("BANKA"),
                "traders" to listOf("CACAO"),
                "AN" to listOf("BANKA", "DOMZI"),
                "xyz" to emptyList(),
                "" to listOf("AGRIX", "BANKA", "CACAO", "DOMZI"),
            ).forEach { (text, found) ->
                viewModel.search(text)
                assertEquals(text, found, codes)
                assertEquals(text, list.view.search)
            }
        }
    }

    @Test
    fun `spaces count in the middle of the search, but not at its ends`() {
        setPrices("AGRIX", "BANKA", "CACAO", "DOMZI")
        marketTest(viewModel()) {
            viewModel.search("  union sav ")
            assertEquals(listOf("BANKA"), codes)
            // The field keeps them. Otherwise nobody could type the second word.
            assertEquals("  union sav ", list.view.search)

            viewModel.search("unionsav")
            assertEquals(emptyList<String>(), codes)

            viewModel.search("   ")
            assertEquals(listOf("AGRIX", "BANKA", "CACAO", "DOMZI"), codes)
        }
    }

    // Sort

    @Test
    fun `the code sorts from A to Z first, and from Z to A when it is chosen again`() {
        setPrices("AGRIX", "BANKA", "CACAO")
        marketTest(viewModel()) {
            viewModel.chooseSort(Code)
            assertEquals(listOf("CACAO", "BANKA", "AGRIX"), codes)

            viewModel.chooseSort(Code)
            assertEquals(listOf("AGRIX", "BANKA", "CACAO"), codes)
        }
    }

    @Test
    fun `the change sorts from the highest first, by the exact percentage`() {
        // Both show 0.50%, but these are 0.500% and 0.503%.
        repository.setPrice("AGRIX", 1_005, reference = 1_000)
        repository.setPrice("BANKA", 10_000, reference = 9_950)
        // A smaller step in rupiah than that of BANKA, but a larger one in percent.
        repository.setPrice("CACAO", 64, reference = 60)
        repository.setPrice("DOMZI", 995, reference = 1_000)
        marketTest(viewModel()) {
            viewModel.chooseSort(Change)
            assertEquals(listOf("CACAO", "BANKA", "AGRIX", "DOMZI"), codes)

            viewModel.chooseSort(Change)
            assertEquals(listOf("DOMZI", "AGRIX", "BANKA", "CACAO"), codes)
        }
    }

    @Test
    fun `high prices do not break the sort by change`() {
        // 45,000 times 50,000 does not fit an Int, and 40,000 times 50,000 does.
        repository.setPrice("AGRIX", 40_000, reference = 45_000)
        repository.setPrice("BANKA", 50_000, reference = 50_000)
        marketTest(viewModel()) {
            viewModel.chooseSort(Change)
            assertEquals(listOf("BANKA", "AGRIX"), codes)

            repository.setPrice("AGRIX", 50_000, reference = 50_000)
            repository.setPrice("BANKA", 40_000, reference = 45_000)
            assertEquals(listOf("AGRIX", "BANKA"), codes)
        }
    }

    @Test
    fun `the traded value sorts from the highest first`() {
        repository.setPrice("AGRIX", 24_600, value = 900_000)
        // More than an Int can hold.
        repository.setPrice("BANKA", 64, value = 5_000_000_000)
        repository.setPrice("CACAO", 1_000, value = 1_000_000)
        marketTest(viewModel()) {
            viewModel.chooseSort(Value)
            assertEquals(listOf("BANKA", "CACAO", "AGRIX"), codes)

            viewModel.chooseSort(Value)
            assertEquals(listOf("AGRIX", "CACAO", "BANKA"), codes)
        }
    }

    @Test
    fun `equal stocks are from A to Z in both directions`() {
        repository.setPrice("AGRIX", 1_010, reference = 1_000, value = 7)
        repository.setPrice("BANKA", 505, reference = 500, value = 7)
        repository.setPrice("CACAO", 2_000, reference = 1_000, value = 8)
        repository.setPrice("DOMZI", 5_050, reference = 5_000, value = 7)
        marketTest(viewModel()) {
            listOf(Change, Value).forEach { sort ->
                viewModel.chooseSort(sort)
                assertEquals("$sort", listOf("CACAO", "AGRIX", "BANKA", "DOMZI"), codes)

                viewModel.chooseSort(sort)
                assertEquals("$sort", listOf("AGRIX", "BANKA", "DOMZI", "CACAO"), codes)
            }
        }
    }

    @Test
    fun `another sort starts with its own first direction`() {
        setPrices("AGRIX")
        marketTest(viewModel()) {
            listOf(
                Change to true,
                Change to false,
                Value to true,
                Value to false,
                Code to false,
                Code to true,
                Value to true,
                Code to false,
            ).forEach { (sort, isDescending) ->
                viewModel.chooseSort(sort)
                assertEquals(sort to isDescending, list.view.sort to list.view.isDescending)
            }
        }
    }

    @Test
    fun `the order follows the prices`() {
        setPrices("AGRIX", "BANKA", "CACAO")
        marketTest(viewModel()) {
            viewModel.chooseSort(Change)
            assertEquals(listOf("AGRIX", "BANKA", "CACAO"), codes)

            repository.setPrice("CACAO", 1_005)
            assertEquals(listOf("CACAO", "AGRIX", "BANKA"), codes)

            repository.setPrice("AGRIX", 995)
            assertEquals(listOf("CACAO", "BANKA", "AGRIX"), codes)
        }
    }

    // Tabs

    @Test
    fun `the watchlist has the stocks with a star, and one that loses it leaves at once`() {
        setPrices("AGRIX", "BANKA", "CACAO", "DOMZI")
        repository.setStars("DOMZI", "BANKA", "CACAO")
        marketTest(viewModel()) {
            viewModel.chooseTab(Watchlist)
            assertEquals(listOf("BANKA", "CACAO", "DOMZI"), codes)

            viewModel.setStar(list.rows[1].code, isInWatchlist = false)
            assertEquals(listOf("BANKA", "DOMZI"), codes)

            viewModel.chooseTab(All)
            assertEquals(listOf("AGRIX", "BANKA", "CACAO", "DOMZI"), codes)
            assertEquals(listOf(false, true, false, true), list.rows.map { it.isInWatchlist })
        }
    }

    @Test
    fun `both tabs share the search and the sort`() {
        setPrices("AGRIX", "BANKA", "CACAO", "DOMZI")
        repository.setStars("BANKA", "CACAO")
        marketTest(viewModel()) {
            viewModel.search("a")
            viewModel.chooseSort(Code)
            assertEquals(listOf("DOMZI", "CACAO", "BANKA", "AGRIX"), codes)

            viewModel.chooseTab(Watchlist)
            assertEquals(listOf("CACAO", "BANKA"), codes)
            assertEquals(MarketView(Watchlist, "a", Code, isDescending = true), list.view)

            viewModel.search("sweet")
            viewModel.chooseTab(All)
            assertEquals(listOf("CACAO"), codes)
            assertEquals(MarketView(All, "sweet", Code, isDescending = true), list.view)
        }
    }

    @Test
    fun `an empty watchlist is not the same as a search without a match`() {
        setPrices("AGRIX", "BANKA")
        marketTest(viewModel()) {
            viewModel.search("xyz")
            assertEquals(emptyList<String>() to false, codes to list.isTabEmpty)

            viewModel.chooseTab(Watchlist)
            assertEquals(emptyList<String>() to true, codes to list.isTabEmpty)

            repository.setStars("BANKA")
            assertEquals(emptyList<String>() to false, codes to list.isTabEmpty)

            viewModel.search("")
            assertEquals(listOf("BANKA") to false, codes to list.isTabEmpty)
        }
    }

    // After the process was killed

    @Test
    fun `the tab, the search, the sort and its direction come back`() {
        setPrices("AGRIX", "BANKA", "CACAO")
        repository.setStars("AGRIX", "BANKA")
        val savedState = SavedStateHandle()
        marketTest(viewModel(savedState)) {
            viewModel.chooseTab(Watchlist)
            viewModel.search(" a")
            viewModel.chooseSort(Value)
            viewModel.chooseSort(Value)
            assertEquals(MarketView(Watchlist, " a", Value, isDescending = false), list.view)
        }

        marketTest(viewModel(savedState.restored())) {
            assertEquals(MarketView(Watchlist, " a", Value, isDescending = false), list.view)
            assertEquals(listOf("AGRIX", "BANKA"), codes)

            // Everything goes on from there.
            viewModel.chooseSort(Value)
            assertEquals(MarketView(Watchlist, " a", Value, isDescending = true), list.view)
        }
    }

    private fun viewModel(savedState: SavedStateHandle = SavedStateHandle()) =
        MarketViewModel(savedState, repository)

    /** The same price, change and value for all of them. */
    private fun setPrices(vararg codes: String) = codes.forEach { repository.setPrice(it, 1_000) }
}
