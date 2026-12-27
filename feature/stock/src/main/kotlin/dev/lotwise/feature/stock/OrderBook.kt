package dev.lotwise.feature.stock

import dev.lotwise.core.model.Lots

/**
 * How many of the [width] pixels the bar of a level with these [lots] fills, when that of the
 * [largest] level fills all of them. Rounded down, but every level with a lot has at least 1 pixel.
 */
internal fun barLength(width: Int, lots: Lots, largest: Lots): Int = TODO()
