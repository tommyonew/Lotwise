package dev.lotwise.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark

// What a whole screen shows instead of its content. Each state fills the space that it gets and
// scrolls when a large text needs more, so it does not belong inside another scrolling element. There,
// EmptyMessage takes the place of EmptyState.

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    CenteredColumn(modifier.progressSemantics()) {
        // The whole column is the progress for TalkBack, so that it reads the text with it.
        CircularProgressIndicator(Modifier.clearAndSetSemantics {})
        Text(
            text = stringResource(R.string.ui_loading),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** There is nothing to show. The [message] says how to change that. No label, no button. */
@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) = EmptyMessage(title, message, modifier.fillAndScroll(), actionLabel, onAction)

/** What [EmptyState] shows, only as high as it needs and without a scroll of its own, for a list. */
@Composable
fun EmptyMessage(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    SpacedColumn(modifier) {
        Message(title, message, Modifier.semantics(mergeDescendants = true) {})
        ActionButton(actionLabel, onAction)
    }
}

/** Something went wrong. TalkBack announces it as soon as it appears. No label, no button. */
@Composable
fun ErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    CenteredColumn(modifier) {
        val announced = Modifier.semantics(mergeDescendants = true) {
            liveRegion = LiveRegionMode.Polite
        }
        Message(title, message, announced)
        ActionButton(actionLabel, onAction)
    }
}

@Composable
private fun CenteredColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) =
    SpacedColumn(modifier.fillAndScroll(), content)

@Composable
private fun Modifier.fillAndScroll() = fillMaxSize().verticalScroll(rememberScrollState())

@Composable
private fun SpacedColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.padding(LotwiseTheme.spacing.large),
        verticalArrangement =
            Arrangement.spacedBy(LotwiseTheme.spacing.large, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun Message(title: String, message: String, modifier: Modifier) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = message,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ActionButton(label: String?, onClick: () -> Unit) {
    if (label != null) {
        Button(onClick) { Text(label, textAlign = TextAlign.Center) }
    }
}

@PreviewLightDark
@Composable
private fun LoadingStatePreview() = LotwiseTheme {
    Surface { LoadingState() }
}

@PreviewLightDark
@Composable
private fun EmptyStatePreview() = LotwiseTheme {
    Surface { EmptyState("Nothing here", "This is how to change that.", actionLabel = "Do it") }
}

@PreviewLightDark
@Composable
private fun ErrorStatePreview() = LotwiseTheme {
    Surface { ErrorState("It did not work", "This is what happens next.", actionLabel = "Retry") }
}
