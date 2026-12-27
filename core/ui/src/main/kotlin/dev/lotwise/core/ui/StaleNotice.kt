package dev.lotwise.core.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewLightDark

/**
 * Says that the link is down and how old the prices are. [since] is a time from [formatTime].
 *
 * TalkBack announces it when it appears, after what it is just saying.
 */
@Composable
fun StaleNotice(since: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Text(
            text = stringResource(R.string.ui_stale_notice, since),
            modifier = Modifier.padding(
                horizontal = LotwiseTheme.spacing.medium,
                vertical = LotwiseTheme.spacing.small,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun StaleNoticePreview() = LotwiseTheme { StaleNotice(since = "14:03:09") }
