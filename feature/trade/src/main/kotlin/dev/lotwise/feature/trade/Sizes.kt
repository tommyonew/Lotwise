package dev.lotwise.feature.trade

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/** The least height and width of everything that can be tapped (SPEC.md §9). */
internal val MinTouchSize = 48.dp

/** This size of a text on the screen. It grows with the text size that the user has set. */
@Composable
internal fun TextUnit.inDp(): Dp = with(LocalDensity.current) { toDp() }
