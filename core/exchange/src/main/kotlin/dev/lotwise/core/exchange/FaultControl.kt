package dev.lotwise.core.exchange

import kotlin.time.Clock
import kotlin.time.Duration

/**
 * Breaks the link of one [SimExchangeClient] on purpose (SPEC.md §5.5). It can be used from any
 * thread. The [clock] is the one of the client.
 */
class FaultControl(clock: Clock) {
    internal val link = Link(clock)

    /**
     * Breaks the link now. For this [duration], nobody can connect again. A drop that is still
     * running never gets shorter.
     */
    fun dropLink(duration: Duration): Unit = link.drop(duration)

    /**
     * Breaks the link as soon as the exchange has accepted the next order, before it tells anybody.
     * An order that it refuses gets its answer, and the fault waits for the next one.
     */
    fun loseNextReply(): Unit = link.loseNextReply()
}
