package dev.lotwise.core.data

import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent

/** The virtual time from [NOON] on. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class VirtualClock(private val scheduler: TestCoroutineScheduler) : Clock {
    override fun now(): Instant = NOON + scheduler.currentTime.milliseconds
}

/** What a flow has brought so far, each value with the virtual time in milliseconds. */
internal class Recording<T>(val job: Job, val updates: List<Pair<Long, T>>) {
    val last: T get() = updates.last().second
}

/** Starts to collect the [flow] and runs everything that happens at once. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <T> TestScope.record(flow: Flow<T>): Recording<T> {
    val updates = mutableListOf<Pair<Long, T>>()
    val job = backgroundScope.launch { flow.collect { updates += currentTime to it } }
    runCurrent()
    return Recording(job, updates)
}
