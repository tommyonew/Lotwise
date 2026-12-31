package dev.lotwise.app

import dev.lotwise.core.model.Side
import kotlinx.serialization.Serializable

/** The places in the bottom bar and in the rail, in their order. */
enum class AppTab { Market, Orders, Portfolio }

/** What can be open. It has plain texts and numbers, because the types of the model cannot be saved. */
@Serializable
sealed interface Screen {
    /** What a tab starts with. Back does not close it. */
    @Serializable
    data object First : Screen

    @Serializable
    data class Stock(val code: String) : Screen

    /** Lies over the screen below it. */
    @Serializable
    sealed interface Ticket : Screen

    /** Without a [price], the ticket starts with the last one. */
    @Serializable
    data class NewOrder(val code: String, val side: Side, val price: Int?) : Ticket

    @Serializable
    data class ChangeOrder(val orderId: String) : Ticket
}

/** A [screen] in the back stack of a [tab]. Every opening has another [id], also of the same screen. */
@Serializable
data class OpenScreen(val id: Int, val tab: AppTab, val screen: Screen) {
    // These two are side by side in a wide window. A stock in another tab is always alone.

    val isMarketList get() = tab == AppTab.Market && screen == Screen.First

    val isMarketStock get() = tab == AppTab.Market && screen is Screen.Stock
}

/**
 * The back stacks of all tabs (SPEC.md §7). Every function returns what is open after it.
 *
 * A callback of a screen comes with the id of that screen. So the second one of two quick taps, or
 * one that comes late, cannot open or close anything else.
 */
@Serializable
data class BackStacks(
    /** All open screens, also those of the hidden tabs. In a tab, each lies on the one before it. */
    val screens: List<OpenScreen> =
        AppTab.entries.map { OpenScreen(id = it.ordinal, tab = it, screen = Screen.First) },
    /** The way of the user from tab to tab. The last one is open, and none is there twice. */
    private val visited: List<AppTab> = listOf(AppTab.Market),
    private val nextId: Int = AppTab.entries.size,
) {
    val tab: AppTab get() = visited.last()

    /** The screen on top is the last one, and "back" goes from there to the first one. */
    val path: List<OpenScreen> get() = visited.flatMap { tab -> screens.filter { it.tab == tab } }

    /** The stock that is open in Market, also below a ticket or while another tab is open. */
    val marketStock: Screen.Stock?
        get() = screens.find { it.isMarketStock }?.screen as Screen.Stock?

    /** A tap on a tab: shows it as it was left, or the first screen of the one that is open. */
    fun choose(tab: AppTab): BackStacks = if (tab == this.tab) toFirst(tab) else show(tab)

    /**
     * Opens a [screen] over the one with the id [from], if that is still on top. While Market is
     * [sideBySide], the user can also tap its list when a stock is open. Then another stock takes
     * the place of that one.
     */
    fun open(screen: Screen, from: Int, sideBySide: Boolean = false): BackStacks {
        val top = path.last()
        return when {
            top.id == from ->
                copy(screens = screens + OpenScreen(nextId, tab, screen), nextId = nextId + 1)

            sideBySide && top.isMarketStock && top.screen != screen &&
                path[path.lastIndex - 1].id == from ->
                close(top.id).open(screen, from)

            else -> this
        }
    }

    /** Changes nothing when only the first screen of the first tab is left. */
    fun back(): BackStacks {
        val top = path.last()
        return when {
            top.screen != Screen.First -> close(top.id)
            visited.size > 1 -> copy(visited = visited.dropLast(1))
            else -> this
        }
    }

    /** Closes the screen with this [id] and what lies on it, if it is still open. */
    fun close(id: Int): BackStacks {
        val closed = screens.find { it.id == id } ?: return this
        return copy(screens = screens.filterNot { it.tab == closed.tab && it.id >= id })
    }

    /**
     * The order of the ticket with this [id] is placed, and the user sees it in Orders. The first
     * screen there is a new one, because the old one may still show the history.
     */
    fun showPlacedOrder(id: Int): BackStacks {
        if (screens.none { it.id == id }) return this
        val otherTabs = close(id).screens.filter { it.tab != AppTab.Orders }
        val first = OpenScreen(nextId, AppTab.Orders, Screen.First)
        return copy(screens = otherTabs + first, nextId = nextId + 1).show(AppTab.Orders)
    }

    private fun toFirst(tab: AppTab) =
        copy(screens = screens.filter { it.tab != tab || it.screen == Screen.First })

    private fun show(tab: AppTab) = copy(visited = visited - tab + tab)
}
