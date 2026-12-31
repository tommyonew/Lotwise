package dev.lotwise.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.lotwise.core.model.ClientOrderId
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.EmptyState
import dev.lotwise.core.ui.R as UiR
import dev.lotwise.feature.market.MarketScreen
import dev.lotwise.feature.portfolio.PortfolioScreen
import dev.lotwise.feature.stock.StockScreen
import dev.lotwise.feature.trade.AmendTicket
import dev.lotwise.feature.trade.OrderTicket
import dev.lotwise.feature.trade.OrdersScreen
import kotlin.time.Duration

/** The screen of a feature. This is where a tap in one feature opens another one (SPEC.md D-05). */
@Composable
internal fun ScreenContent(
    open: OpenScreen,
    marketStock: Screen.Stock?,
    isSideBySide: Boolean,
    contentPadding: PaddingValues,
    onOpen: (Screen) -> Unit,
    onClose: () -> Unit,
    onPlaced: () -> Unit,
    onDropLink: (Duration) -> Unit,
    onLoseNextReply: () -> Unit,
) {
    val onStockClick = { code: StockCode -> onOpen(Screen.Stock(code.value)) }
    when (val screen = open.screen) {
        Screen.First -> when (open.tab) {
            AppTab.Market -> MarketScreen(
                onStockClick = onStockClick,
                // Otherwise the row would light up while the list goes away for its stock.
                openStock = marketStock?.takeIf { isSideBySide }?.let { StockCode(it.code) },
                // Side by side, the list is between the rail and the stock.
                contentPadding = if (isSideBySide) contentPadding.vertical() else contentPadding,
            )

            AppTab.Orders -> OrdersScreen(
                onAmend = { onOpen(Screen.ChangeOrder(it.value)) },
                contentPadding = contentPadding,
            )

            AppTab.Portfolio -> PortfolioScreen(
                onStockClick = onStockClick,
                onDropLink = onDropLink,
                onLoseNextReply = onLoseNextReply,
                contentPadding = contentPadding,
            )
        }

        is Screen.Stock -> StockWithBack(
            code = screen.code,
            onOpen = onOpen,
            onBack = onClose.takeUnless { isSideBySide && open.isMarketStock },
            contentPadding = contentPadding,
        )

        is Screen.NewOrder -> OrderTicket(
            code = StockCode(screen.code),
            side = screen.side,
            price = screen.price?.let(::Price),
            onPlaced = onPlaced,
        )

        is Screen.ChangeOrder -> AmendTicket(ClientOrderId(screen.orderId), onDone = onClose)
    }
}

private fun PaddingValues.vertical() =
    PaddingValues(top = calculateTopPadding(), bottom = calculateBottomPadding())

/** Without [onBack], the list is beside the stock, and there is no button to go back to it. */
@Composable
private fun StockWithBack(
    code: String,
    onOpen: (Screen) -> Unit,
    onBack: (() -> Unit)?,
    contentPadding: PaddingValues,
) {
    val direction = LocalLayoutDirection.current
    val start = contentPadding.calculateStartPadding(direction)
    val top = contentPadding.calculateTopPadding()
    // The stock stays at the same place in the code, or a resize would start it again.
    Column {
        if (onBack != null) {
            IconButton(onBack, Modifier.padding(start = start, top = top)) {
                Icon(painterResource(UiR.drawable.ic_arrow_back), stringResource(R.string.app_back))
            }
        }
        StockScreen(
            code = StockCode(code),
            // A tap on a price says nothing about the side. The user can change it in the ticket.
            onPriceClick = { onOpen(Screen.NewOrder(code, Side.Buy, it.value)) },
            onBuy = { onOpen(Screen.NewOrder(code, Side.Buy, price = null)) },
            onSell = { onOpen(Screen.NewOrder(code, Side.Sell, price = null)) },
            contentPadding = PaddingValues(
                start = start,
                top = if (onBack == null) top else 0.dp,
                end = contentPadding.calculateEndPadding(direction),
                bottom = contentPadding.calculateBottomPadding(),
            ),
        )
    }
}

/** What is beside the list until the user chooses a stock. */
@Composable
internal fun NoStock(contentPadding: PaddingValues) = EmptyState(
    title = stringResource(R.string.app_no_stock_title),
    message = stringResource(R.string.app_no_stock_message),
    modifier = Modifier.padding(contentPadding),
)
