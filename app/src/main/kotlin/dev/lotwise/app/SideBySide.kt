package dev.lotwise.app

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldDefaults
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.navigation3.scene.SceneStrategy
import dev.lotwise.core.ui.LotwiseTheme

/** Shows the list and the stock of Market side by side, and nothing else. See [sideMetadata]. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal val SideBySideSceneStrategy: SceneStrategy<OpenScreen> = ListDetailSceneStrategy(
    shouldHandleSinglePaneLayout = false,
    // The default closes the list together with the stock, because both sides are there without a
    // stock too.
    backNavigationBehavior = BackNavigationBehavior.PopLatest,
    directive = PaneScaffoldDirective(
        maxHorizontalPartitions = 2,
        horizontalPartitionSpacerSize = LotwiseTheme.spacing.large,
        maxVerticalPartitions = 1,
        verticalPartitionSpacerSize = 0.dp,
        // The list is as wide as on a phone, and the stock gets the rest.
        defaultPanePreferredWidth = 360.dp,
        defaultPanePreferredHeight = PaneScaffoldDirective.Default.defaultPanePreferredHeight,
        excludedBounds = emptyList(),
        // Or the search would take the focus when the user comes from another tab, and the keyboard
        // would come up.
        shouldAutoFocusCurrentDestination = false,
    ),
    adaptStrategies = ListDetailPaneScaffoldDefaults.adaptStrategies(),
    paneExpansionDragHandle = null,
    paneExpansionState = null,
)

/** On which side the screen is, if any. [noStock] is beside the list while no stock is open. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
internal fun OpenScreen.sideMetadata(noStock: @Composable () -> Unit): Map<String, Any> = when {
    isMarketList -> ListDetailSceneStrategy.listPane { noStock() }
    isMarketStock -> ListDetailSceneStrategy.detailPane()
    else -> emptyMap()
}
