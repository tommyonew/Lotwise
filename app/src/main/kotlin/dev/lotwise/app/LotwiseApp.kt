package dev.lotwise.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.metadata
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.lotwise.core.ui.LotwiseTheme
import dev.lotwise.core.ui.StaleNotice
import dev.lotwise.core.ui.formatTime
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Instant

/** From this width of the window on, the tabs are in a rail and a ticket is a dialog (SPEC.md §7). */
private val WideWindow = 600.dp

/** From this width of the window on, Market shows the list and the stock side by side. */
private val SideBySideWindow = 840.dp

@Composable
internal fun rememberIsWide() = rememberIsFrom(WideWindow)

/** Changes only when the window crosses the [width], and not with every step of a resize. */
@Composable
private fun rememberIsFrom(width: Dp): State<Boolean> {
    val window = LocalWindowInfo.current
    return remember(window) { derivedStateOf { window.containerDpSize.width >= width } }
}

/** The whole app: the tabs and the screens that are open in them. */
@Composable
fun LotwiseApp(
    onDropLink: (Duration) -> Unit,
    onLoseNextReply: () -> Unit,
    viewModel: ShellViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var stacks by rememberSerializable { mutableStateOf(BackStacks()) }
    val isWide by rememberIsWide()
    val isSideBySide by rememberIsFrom(SideBySideWindow)
    AppFrame(
        tab = stacks.tab,
        isWide = isWide,
        pricesFrom = state.pricesFrom,
        onTabClick = { stacks = stacks.choose(it) },
    ) { contentPadding ->
        // The entries stay as they are until another screen opens, so they ask for what is newest.
        val screenContent by rememberUpdatedState<@Composable (OpenScreen) -> Unit> { open ->
            ScreenContent(
                open = open,
                marketStock = stacks.marketStock,
                isSideBySide = isSideBySide,
                contentPadding = contentPadding,
                onOpen = { stacks = stacks.open(it, from = open.id, isSideBySide) },
                onClose = { stacks = stacks.close(open.id) },
                onPlaced = { stacks = stacks.showPlacedOrder(open.id) },
                onDropLink = onDropLink,
                onLoseNextReply = onLoseNextReply,
            )
        }
        val noStock by rememberUpdatedState<@Composable () -> Unit> { NoStock(contentPadding) }
        // Of all tabs, so that a hidden one keeps its view models and its scroll places.
        val entries = rememberDecoratedNavEntries(
            backStack = stacks.screens,
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        ) { open ->
            val metadata = open.ticketMetadata() + open.sideMetadata { noStock() }
            NavEntry(open, contentKey = open.id, metadata = metadata) { screenContent(it) }
        }
        val ticketStrategy = remember { TicketSceneStrategy { id -> stacks = stacks.close(id) } }
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        NavDisplay(
            entries = stacks.path.map { open -> entries.first { it.contentKey == open.id } },
            sceneStrategies = listOfNotNull(
                ticketStrategy,
                SideBySideSceneStrategy.takeIf { isSideBySide },
            ),
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            popTransitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            onBack = { stacks = stacks.back() },
        )
        // The window of a ticket handles back by itself. This is for the moment before it is there:
        // NavDisplay would close the ticket together with the screen below it.
        BackHandler(enabled = stacks.path.last().screen is Screen.Ticket) { stacks = stacks.back() }
    }
}

private fun OpenScreen.ticketMetadata() = metadata {
    when (screen) {
        is Screen.NewOrder -> put(TicketTitle, R.string.app_new_order)
        is Screen.ChangeOrder -> put(TicketTitle, R.string.app_change_order)
        is Screen.Stock, Screen.First -> Unit
    }
}

/**
 * The [content] gets the space that the system bars, the bar of the app and the keyboard cover. With
 * [pricesFrom], the banner of a lost connection is above it.
 */
@Composable
private fun AppFrame(
    tab: AppTab,
    isWide: Boolean,
    pricesFrom: Instant?,
    onTabClick: (AppTab) -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) = Scaffold(
    bottomBar = { if (!isWide) TabBar(tab, onTabClick) },
    contentWindowInsets = WindowInsets(),
) { bar ->
    // The content stays at the same place in the code, or a resize or a banner would close all
    // screens.
    Row {
        if (isWide) TabRail(tab, onTabClick)
        // The keyboard comes over the bar, so only the higher one of the two counts.
        val covered = WindowInsets.safeDrawing
            .union(WindowInsets(bottom = bar.calculateBottomPadding()))
        val sides = if (isWide) WindowInsetsSides.End else WindowInsetsSides.Horizontal
        Column {
            if (pricesFrom != null) {
                ConnectionBanner(pricesFrom, covered.only(sides + WindowInsetsSides.Top))
            }
            // The banner is already below the upper system bar.
            val vertical =
                if (pricesFrom == null) WindowInsetsSides.Vertical else WindowInsetsSides.Bottom
            content(covered.only(sides + vertical).asPaddingValues())
        }
    }
}

/** Its colour also lies behind the system bars and the camera, and its text does not. */
@Composable
private fun ConnectionBanner(pricesFrom: Instant, covered: WindowInsets) =
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer) {
        StaleNotice(
            since = pricesFrom.formatTime(ZoneId.systemDefault()),
            modifier = Modifier.windowInsetsPadding(covered),
        )
    }

@Composable
private fun TabBar(open: AppTab, onTabClick: (AppTab) -> Unit) = NavigationBar {
    val colors = MaterialTheme.colorScheme
    AppTab.entries.forEach { tab ->
        NavigationBarItem(
            selected = tab == open,
            onClick = { onTabClick(tab) },
            icon = { TabIcon(tab, isOpen = tab == open) },
            label = { TabLabel(tab) },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = colors.onPrimaryContainer,
                selectedTextColor = colors.onSurface,
                indicatorColor = colors.primaryContainer,
            ),
        )
    }
}

@Composable
private fun TabRail(open: AppTab, onTabClick: (AppTab) -> Unit) = NavigationRail {
    val colors = MaterialTheme.colorScheme
    // With large text, the tabs can be higher than a low window.
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppTab.entries.forEach { tab ->
            NavigationRailItem(
                selected = tab == open,
                onClick = { onTabClick(tab) },
                icon = { TabIcon(tab, isOpen = tab == open) },
                label = { TabLabel(tab) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = colors.onPrimaryContainer,
                    selectedTextColor = colors.onSurface,
                    indicatorColor = colors.primaryContainer,
                ),
            )
        }
    }
}

/**
 * It keeps away from the edge of the window. Where a large text does not fit into its third of a
 * narrow bar, it gets a little smaller, because its word would break.
 */
@Composable
private fun TabLabel(tab: AppTab) {
    val fontSize = LocalTextStyle.current.fontSize
    Text(
        text = stringResource(tab.label),
        modifier = Modifier.padding(horizontal = LotwiseTheme.spacing.extraSmall),
        autoSize = TextAutoSize.StepBased(minFontSize = fontSize / 2, maxFontSize = fontSize),
        maxLines = 1,
    )
}

/** The tab that is open has a filled icon, so that it does not depend on the colour. */
@Composable
private fun TabIcon(tab: AppTab, isOpen: Boolean) {
    val icon = when (tab) {
        AppTab.Market -> if (isOpen) R.drawable.app_ic_market_full else R.drawable.app_ic_market

        AppTab.Orders -> if (isOpen) R.drawable.app_ic_orders_full else R.drawable.app_ic_orders

        AppTab.Portfolio ->
            if (isOpen) R.drawable.app_ic_portfolio_full else R.drawable.app_ic_portfolio
    }
    Icon(painterResource(icon), contentDescription = null)
}

private val AppTab.label
    get() = when (this) {
        AppTab.Market -> R.string.app_market
        AppTab.Orders -> R.string.app_orders
        AppTab.Portfolio -> R.string.app_portfolio
    }
