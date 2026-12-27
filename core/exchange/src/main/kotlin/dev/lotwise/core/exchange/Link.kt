package dev.lotwise.core.exchange

import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The link between a client and its exchange. It is safe to use from several threads at once.
 *
 * Whoever uses it first asks for a connection, which is a [Job] that completes when the link breaks.
 * So a call that began before a drop never takes the next connection for its own.
 */
internal class Link(private val clock: Clock) {
    private val mutableState = MutableStateFlow(LinkState.Down)

    val state: StateFlow<LinkState> = mutableState.asStateFlow()

    // All of these are used only inside synchronized(this).

    /** There is a new one after each drop, and it is there before somebody has opened it. */
    private var connection: CompletableJob = Job()

    private var downUntil = Instant.DISTANT_PAST

    private var losesNextReply = false

    /** The connection of a link that is up. Throws [LinkDown] while it is down. */
    fun connection(): Job = synchronized(this) {
        if (state.value == LinkState.Down) throw LinkDown()
        connection
    }

    /** A connection to [open]. Throws [LinkDown] while a drop is not over. */
    fun newConnection(): Job = synchronized(this) {
        if (state.value == LinkState.Down && clock.now() < downUntil) throw LinkDown()
        connection
    }

    /** Brings the link up. Throws [LinkDown] when it broke since [newConnection]. */
    fun open(connection: Job): Unit = synchronized(this) {
        connection.requireUp()
        mutableState.value = LinkState.Connected
    }

    fun drop(duration: Duration): Unit = synchronized(this) {
        downUntil = maxOf(downUntil, clock.now() + duration)
        val broken = connection
        connection = Job()
        // Both can run code of others at once, so they come last.
        mutableState.value = LinkState.Down
        broken.complete()
    }

    fun loseNextReply(): Unit = synchronized(this) { losesNextReply = true }

    /** Breaks the link when the reply that is on its way over this [connection] must get lost. */
    fun onReply(connection: Job): Unit = synchronized(this) {
        if (losesNextReply && connection.isActive) {
            losesNextReply = false
            drop(Duration.ZERO)
        }
    }
}

/** Throws [LinkDown] when this connection of a [Link] is broken. */
internal fun Job.requireUp() {
    if (!isActive) throw LinkDown()
}
