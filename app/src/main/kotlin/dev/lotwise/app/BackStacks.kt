package dev.lotwise.app

import dev.lotwise.core.model.Side
import kotlinx.serialization.Serializable

/** The places in the bottom bar and in the rail, in their order. */
enum class AppTab { Market, Orders, Portfolio }

/** What can be open. It has plain texts and numbers, because the types of the model cannot be saved. */
@Serializable
sealed interface Screen {
    /** What a tab starts with. It never closes. */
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
data class OpenScreen(val id: Int, val tab: AppTab, val screen: Screen)

/**
 * The back stacks of all tabs (SPEC.md §7). Every function returns what is open after it.
 *
 * A callback of a screen comes with the id of that screen. So the second one of two quick taps, or
 * one that comes late, cannot open or close anything else.
 */
@Serializable
data class BackStacks(val screens: List<OpenScreen> = emptyList()) {
    val tab: AppTab get() = TODO()

    val path: List<OpenScreen> get() = TODO()

    fun choose(tab: AppTab): BackStacks = TODO()

    fun open(screen: Screen, from: Int): BackStacks = TODO()

    fun back(): BackStacks = TODO()

    fun close(id: Int): BackStacks = TODO()

    fun showPlacedOrder(id: Int): BackStacks = TODO()
}
