package dev.lotwise.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** The contrast ratio of the accessibility guidelines (WCAG 2), from 1 to 21. */
fun contrast(one: Color, other: Color): Float {
    val lighter = maxOf(one.luminance(), other.luminance())
    val darker = minOf(one.luminance(), other.luminance())
    return (lighter + 0.05f) / (darker + 0.05f)
}
