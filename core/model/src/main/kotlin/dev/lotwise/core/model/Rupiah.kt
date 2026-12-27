package dev.lotwise.core.model

/**
 * An amount of money in whole rupiah (SPEC.md D-07). It can be negative, because a profit can be a
 * loss.
 */
@JvmInline
value class Rupiah(val value: Long) : Comparable<Rupiah> {
    /** Throws when the sum does not fit a Long. */
    operator fun plus(other: Rupiah): Rupiah = Rupiah(Math.addExact(value, other.value))

    /** Throws when the difference does not fit a Long. */
    operator fun minus(other: Rupiah): Rupiah = Rupiah(Math.subtractExact(value, other.value))

    override fun compareTo(other: Rupiah): Int = value.compareTo(other.value)
}
