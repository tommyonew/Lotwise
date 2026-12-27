package dev.lotwise.feature.portfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlin.time.Duration

/** Shows nothing. Only the debug variant has the menu (SPEC.md §5.5). */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ConnectionMenu(
    onDropLink: (Duration) -> Unit,
    onLoseNextReply: () -> Unit,
    modifier: Modifier = Modifier,
) = Unit
