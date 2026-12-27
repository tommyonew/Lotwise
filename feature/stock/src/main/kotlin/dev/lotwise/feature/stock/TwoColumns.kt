package dev.lotwise.feature.stock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import dev.lotwise.core.ui.LotwiseTheme

/** In multiples of the text size, so that "Previous close" and a price of five digits fit. */
private const val MIN_COLUMN_WIDTH = 10

/**
 * [first] and [second] side by side, or below each other where the text is too large for that.
 *
 * What counts is the width that this element gets. The numbers do not count: the columns would
 * otherwise jump whenever one gets a digit more.
 */
@Composable
internal fun TwoColumns(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LotwiseTheme.spacing
    val minWidth = textSize() * MIN_COLUMN_WIDTH
    BoxWithConstraints(modifier) {
        if (maxWidth >= minWidth + spacing.large + minWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.large)) {
                Box(Modifier.weight(1f)) { first() }
                Box(Modifier.weight(1f)) { second() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
                first()
                second()
            }
        }
    }
}

/** The size of the texts in the columns, which grows with the text size that the user has set. */
@Composable
internal fun textSize(): Dp =
    with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.fontSize.toDp() }
