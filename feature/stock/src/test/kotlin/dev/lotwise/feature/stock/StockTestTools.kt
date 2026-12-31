package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.LayoutDirection
import dev.lotwise.core.data.FakeMarketRepository
import dev.lotwise.core.data.PriceLevel
import dev.lotwise.core.data.StockBook
import dev.lotwise.core.data.StockCandle
import dev.lotwise.core.data.StockQuote
import dev.lotwise.core.data.StockTrade
import dev.lotwise.core.data.stockDetails
import dev.lotwise.core.data.stockInfo
import dev.lotwise.core.data.stockQuote
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.LotwiseTheme
import java.util.TimeZone
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.rules.ExternalResource

val BANKA = StockCode("BANKA")
val CACAO = StockCode("CACAO")

/** The stocks BANKA and CACAO, still without a price. */
fun market() = FakeMarketRepository(
    persistentListOf(stockInfo("BANKA", "Banka Company"), stockInfo("CACAO", "Cacao Traders")),
)

fun FakeMarketRepository.setStock(
    code: StockCode,
    quote: StockQuote = stockQuote(1_005, reference = 1_000),
    bids: ImmutableList<PriceLevel> = persistentListOf(),
    offers: ImmutableList<PriceLevel> = persistentListOf(),
    trades: List<StockTrade> = emptyList(),
) = setStock(code, stockDetails(quote, StockBook(bids, offers), trades))

/** The levels of one side of a book, each as a price and its lots. */
fun levels(vararg levels: Pair<Int, Int>): ImmutableList<PriceLevel> =
    levels.map { (price, lots) -> PriceLevel(Price(price), Lots(lots)) }.toImmutableList()

/** 10:32:00 in Jakarta. */
val TRADING_TIME = Instant.parse("2026-12-28T03:32:00Z")

/** A trade with as many lots as its [number], and as many seconds after [TRADING_TIME]. */
fun trade(number: Int, price: Int = 1_005, second: Int = number) =
    StockTrade(number.toLong(), Price(price), Lots(number), TRADING_TIME + second.seconds)

/** The trades with these [numbers], from the newest to the oldest. */
fun trades(numbers: IntRange): List<StockTrade> = numbers.reversed().map { trade(it) }

/** A candle with as many lots as its [number], and as many times 10 seconds after [TRADING_TIME]. */
fun candle(
    number: Int,
    open: Int = 1_000,
    high: Int = 1_010,
    low: Int = 995,
    close: Int = 1_005,
    lots: Int = number,
) = StockCandle(
    start = TRADING_TIME + (number * 10).seconds,
    open = Price(open),
    high = Price(high),
    low = Price(low),
    close = Price(close),
    lots = Lots(lots),
)

/** The time zone of the phone, which is that of Jakarta until a test changes it. */
class PhoneTimeZone : ExternalResource() {
    private val original = TimeZone.getDefault()

    override fun before() = set("Asia/Jakarta")

    override fun after() = TimeZone.setDefault(original)

    fun set(id: String) = TimeZone.setDefault(TimeZone.getTimeZone(id))
}

fun ComposeContentTestRule.showStock(
    repository: FakeMarketRepository,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onPriceClick: (Price) -> Unit = {},
    onBuy: () -> Unit = {},
    onSell: () -> Unit = {},
    direction: LayoutDirection = LayoutDirection.Ltr,
    readTheme: @Composable () -> Unit = {},
) {
    val viewModel = StockViewModel(BANKA.value, repository)
    setContent {
        LotwiseTheme {
            readTheme()
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Surface {
                    StockScreen(
                        code = BANKA,
                        onPriceClick = onPriceClick,
                        onBuy = onBuy,
                        onSell = onSell,
                        modifier = modifier,
                        contentPadding = contentPadding,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }
}
