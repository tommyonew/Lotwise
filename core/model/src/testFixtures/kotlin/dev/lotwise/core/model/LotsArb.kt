package dev.lotwise.core.model

import io.kotest.property.Arb
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.map

/** Numbers of lots that one order may have (SPEC.md §4.3). Both ends of [range] are edge cases. */
fun Arb.Companion.lots(range: IntRange = 1..50_000): Arb<Lots> = Arb.int(range).map { Lots(it) }
