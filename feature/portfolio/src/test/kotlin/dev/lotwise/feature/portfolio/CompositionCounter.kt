package dev.lotwise.feature.portfolio

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import org.junit.rules.ExternalResource

/**
 * Counts how often Compose runs each composable function of this module. A function that Compose
 * skips, because nothing has changed for it, does not count.
 *
 * It needs nothing in the main code: the Compose compiler reports the start of every composable
 * function to a tracer, for the profiler of Android Studio, and this is such a tracer. The names are
 * those in the code, without the package. Lambdas have no name and are left out.
 */
@OptIn(InternalComposeTracingApi::class)
class CompositionCounter : ExternalResource() {
    private val counts = mutableMapOf<String, Int>()

    /** The functions that have run since the last [reset], and how often. */
    val runs: Map<String, Int> get() = counts.toMap()

    fun reset() = counts.clear()

    override fun before() = Composer.setTracer(
        object : CompositionTracer {
            override fun isTraceInProgress() = true

            /** The [info] is like `dev.lotwise.feature.portfolio.Total (PortfolioFigures.kt:20)`. */
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                val function = info.substringBefore(" (")
                if (function.startsWith(MODULE) && "<anonymous>" !in function) {
                    counts.merge(function.removePrefix(MODULE), 1, Int::plus)
                }
            }

            override fun traceEventEnd() = Unit
        },
    )

    override fun after() = Composer.setTracer(null)

    private companion object {
        const val MODULE = "dev.lotwise.feature.portfolio."
    }
}
