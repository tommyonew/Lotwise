package dev.lotwise.feature.trade

import androidx.lifecycle.ViewModel
import dev.lotwise.core.model.OrderProblem
import kotlinx.coroutines.flow.StateFlow

/**
 * What the ticket for a new order and the one for a change have in common: a price and lots that the
 * user edits, and one try at a time to send them.
 *
 * Everything here runs on the main thread, so a tap sees what the one before it has done.
 */
sealed class TicketEditor : ViewModel() {
    internal abstract val uiState: StateFlow<TicketUiState>

    /** The digits of the price in the ticket now, which can be newer than the last [uiState]. */
    internal abstract val priceDigits: String

    internal abstract val lotsDigits: String

    /** What follows from the ticket now. Null until everything is known that it needs. */
    internal abstract val numbersNow: TicketNumbers?

    private var isReported = false

    // What the user does is lost while an order is on its way. A change ends all messages.

    internal abstract fun setPrice(digits: String)

    internal abstract fun setLots(digits: String)

    /** Sends what is in the ticket, unless that is on its way or done already. */
    internal abstract fun place()

    // All that changes a number returns what the ticket has then, and the field shows that at once.
    // If it waited for the next state, it could show another number than the one that a tap sends.

    internal fun typePrice(text: String) = editPrice(digitsOf(text))

    internal fun typeLots(text: String) = editLots(digitsOf(text))

    internal fun stepPrice(step: Step) = editPrice(numbersNow?.priceAfter(step)?.run { "$value" })

    internal fun stepLots(step: Step) = editLots(numbersNow?.lotsAfter(step)?.run { "$value" })

    /** Sets the lots to this [percent] of the most that are possible. */
    internal fun usePercent(percent: Int) = editLots(numbersNow?.lotsFor(percent)?.run { "$value" })

    /**
     * Calls [onDone] the first time only. A finished ticket can be drawn again, as in a new activity,
     * and its caller would then close something else. After a new start of the app it calls again,
     * because the ticket is open again too.
     */
    internal fun reportOnce(onDone: () -> Unit) {
        if (isReported) return
        isReported = true
        onDone()
    }

    private fun editPrice(digits: String?): String {
        if (digits != null && digits != priceDigits) setPrice(digits)
        return priceDigits
    }

    private fun editLots(digits: String?): String {
        if (digits != null && digits != lotsDigits) setLots(digits)
        return lotsDigits
    }
}

internal sealed interface Progress {
    /** The [problems] and the [message] are from the last try. */
    data class Editing(
        val problems: List<OrderProblem> = emptyList(),
        val message: TicketMessage? = null,
    ) : Progress

    data object Sending : Progress

    data object Finished : Progress
}

/** The problems that the repository has found in what is in the ticket. */
internal val Progress.answered get() = (this as? Progress.Editing)?.problems.orEmpty()

/**
 * An answered problem that the ticket now finds itself is no longer needed, because the ticket also
 * sees when it is solved. The old answer would come back then.
 */
internal fun Progress.withoutFound(numbers: TicketNumbers?): Progress =
    if (this is Progress.Editing && numbers != null) copy(problems = numbers.onlyAnswered) else this
