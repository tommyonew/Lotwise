package dev.lotwise.app

import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavMetadataKey
import androidx.navigation3.runtime.get
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import dev.lotwise.core.ui.LotwiseTheme

/** What a ticket fills at most by itself. */
private val MaxTicketWidth = 480.dp

/** The title of a ticket, as a text resource. Only the entry of a ticket has one. */
internal object TicketTitle : NavMetadataKey<Int>

/** Shows a ticket over the screen below it. [onClose] gets the id of the ticket. */
internal class TicketSceneStrategy(private val onClose: (Int) -> Unit) : SceneStrategy<OpenScreen> {
    override fun SceneStrategyScope<OpenScreen>.calculateScene(
        entries: List<NavEntry<OpenScreen>>,
    ): Scene<OpenScreen>? {
        val ticket = entries.last()
        val title = ticket.metadata[TicketTitle] ?: return null
        return TicketScene(ticket, title, entries.dropLast(1), onClose)
    }
}

private data class TicketScene(
    private val ticket: NavEntry<OpenScreen>,
    @param:StringRes private val title: Int,
    override val overlaidEntries: List<NavEntry<OpenScreen>>,
    private val onClose: (Int) -> Unit,
) : OverlayScene<OpenScreen> {
    override val key = ticket.contentKey
    override val entries = listOf(ticket)
    override val previousEntries = overlaidEntries
    override val content = @Composable {
        val isWide by rememberIsWide()
        val close = { onClose(ticket.contentKey as Int) }
        if (isWide) {
            TicketDialog(stringResource(title), close) { ticket.Content() }
        } else {
            TicketSheet(stringResource(title), close) { ticket.Content() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TicketSheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) =
    ModalBottomSheet(
        onDismissRequest = onClose,
        modifier = Modifier.semantics { paneTitle = title },
        // Never half open, because the button of the ticket would be out of sight.
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        // The keyboard is one of them, so the ticket gets the space above it and scrolls there.
        contentWindowInsets = { WindowInsets.safeDrawing },
    ) { content() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TicketDialog(title: String, onClose: () -> Unit, content: @Composable () -> Unit) =
    // As large as the window, because only then does it know which part the keyboard covers.
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().pointerInput(onClose) { detectTapGestures { onClose() } })
            Surface(
                modifier = Modifier
                    .safeDrawingPadding()
                    .padding(LotwiseTheme.spacing.medium)
                    .widthIn(max = MaxTicketWidth)
                    .semantics { paneTitle = title },
                shape = MaterialTheme.shapes.extraLarge,
                color = BottomSheetDefaults.ContainerColor,
                content = content,
            )
        }
    }
