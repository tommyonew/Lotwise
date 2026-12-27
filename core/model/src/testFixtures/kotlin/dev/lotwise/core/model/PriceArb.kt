package dev.lotwise.core.model

import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary

/** The valid prices up to 100,000, band by band. Written out from the table in SPEC.md §4.1. */
private val BANDS: List<List<Int>> = listOf(
    50..199 step 1,
    200..498 step 2,
    500..1_995 step 5,
    2_000..4_990 step 10,
    5_000..100_000 step 25,
).map { it.toList() }

/**
 * Valid prices up to 100,000. Each band is equally likely, although the last one holds most of the
 * prices. The first and the last price of each band are edge cases.
 */
fun Arb.Companion.price(): Arb<Price> = arbitrary(
    edgecases = BANDS.flatMap { listOf(Price(it.first()), Price(it.last())) },
) { source -> Price(BANDS.random(source.random).random(source.random)) }
