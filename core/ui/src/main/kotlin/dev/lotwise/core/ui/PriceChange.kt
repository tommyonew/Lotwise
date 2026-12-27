package dev.lotwise.core.ui

import dev.lotwise.core.model.Price

enum class PriceDirection { Up, Down, Unchanged }

data class PriceChange(val last: Price, val reference: Price) {
    val direction: PriceDirection get() = TODO()

    val basisPoints: Int get() = TODO()
}
