package dev.lotwise.feature.portfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Faults of the link to try out (SPEC.md §5.5). The release variant has an empty one instead. */
@Composable
internal fun ConnectionMenu(
    onDropLink: (Duration) -> Unit,
    onLoseNextReply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isOpen by remember { mutableStateOf(false) }
    val entries = listOf(
        R.string.portfolio_drop_for_10_seconds to { onDropLink(10.seconds) },
        R.string.portfolio_drop_for_1_minute to { onDropLink(1.minutes) },
        R.string.portfolio_lose_next_reply to onLoseNextReply,
    )
    Box(modifier) {
        TextButton(onClick = { isOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.portfolio_connection))
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            entries.forEach { (text, action) ->
                DropdownMenuItem(
                    text = { Text(stringResource(text)) },
                    onClick = {
                        isOpen = false
                        action()
                    },
                )
            }
        }
    }
}
