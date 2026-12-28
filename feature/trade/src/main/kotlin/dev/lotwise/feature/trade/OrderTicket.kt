package dev.lotwise.feature.trade

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lotwise.core.model.Lots
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah
import dev.lotwise.core.model.Side
import dev.lotwise.core.model.StockCode
import dev.lotwise.core.ui.ErrorState
import dev.lotwise.core.ui.LoadingState
import dev.lotwise.core.ui.LotwiseTheme
import kotlinx.collections.immutable.persistentListOf

/** In a wider ticket, the eye would lose the way from a label to its value. */
private val MaxContentWidth = 480.dp

/** The parts of the most possible lots that have a button. */
private val PERCENTS = listOf(25, 50, 75, 100)

/** The width of a percent button, in multiples of the text size. */
private const val MIN_PERCENT_WIDTH = 4

/**
 * The ticket for a new order. It is only the content of a bottom sheet or a dialog, which has to be
 * at least 280 dp wide, and it scrolls by itself.
 *
 * It starts with this [side] and [price], or without a price with the last one. It calls [onPlaced]
 * once, as soon as the order is in Orders. Until then the ticket stays, also when the order could
 * not be placed.
 *
 * Every time that a ticket is opened, it needs a `ViewModelStoreOwner` of its own, such as an entry
 * of the back stack. Otherwise it would be the old one, which is finished.
 */
@Composable
fun OrderTicket(
    code: StockCode,
    side: Side,
    price: Price?,
    onPlaced: () -> Unit,
    modifier: Modifier = Modifier,
    // Without the key, another ticket in the same place would get the view model of the first one.
    viewModel: TicketViewModel = hiltViewModel<TicketViewModel, TicketViewModel.Factory>(
        key = "${code.value} $side ${price?.value}",
    ) { it.create(code.value, side, price?.value) },
) = TicketScreen(viewModel, onPlaced, modifier, onSideChange = viewModel::setSide)

/** One of the two tickets. It calls [onDone] once, when there is nothing left to do in it. */
@Composable
internal fun TicketScreen(
    viewModel: TicketEditor,
    onDone: () -> Unit,
    modifier: Modifier,
    onSideChange: (Side) -> Unit = {},
) {
    key(viewModel) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        when (val content = state.content) {
            TicketContent.Loading -> LoadingState(modifier)

            TicketContent.NoConnection -> ErrorState(
                title = stringResource(R.string.trade_no_connection_title),
                message = stringResource(R.string.trade_no_connection_message),
                modifier = modifier,
            )

            is TicketContent.Form -> TicketForm(
                form = content,
                onSideChange = onSideChange,
                onPriceType = viewModel::typePrice,
                onPriceStep = viewModel::stepPrice,
                onLotsType = viewModel::typeLots,
                onLotsStep = viewModel::stepLots,
                onPercentClick = viewModel::usePercent,
                onPlace = viewModel::place,
                priceNow = viewModel::priceDigits,
                lotsNow = viewModel::lotsDigits,
                modifier = modifier,
            )

            is TicketContent.Ended ->
                EndedOrder(content, onClose = { viewModel.reportOnce(onDone) }, modifier)
        }
        if (state.isFinished) {
            val currentOnDone by rememberUpdatedState(onDone)
            LaunchedEffect(Unit) { viewModel.reportOnce(currentOnDone) }
        }
    }
}

/**
 * The [priceNow] and the [lotsNow] are the digits in the ticket now. They can be newer than those of the
 * [form], when the order of the ticket has just changed.
 */
@Composable
private fun TicketForm(
    form: TicketContent.Form,
    onSideChange: (Side) -> Unit,
    onPriceType: (String) -> String,
    onPriceStep: (Step) -> String,
    onLotsType: (String) -> String,
    onLotsStep: (Step) -> String,
    onPercentClick: (Int) -> String,
    onPlace: () -> Unit,
    priceNow: () -> String,
    lotsNow: () -> String,
    modifier: Modifier = Modifier,
) {
    val priceField = remember { TextFieldState(form.price.digits) }
    val lotsField = remember { TextFieldState(form.lots.digits) }

    /** Returns whether the user has seen the numbers of now. */
    fun showNow(): Boolean {
        val isSeen = priceField.has(priceNow()) && lotsField.has(lotsNow())
        priceField.show(priceNow())
        lotsField.show(lotsNow())
        return isSeen
    }
    SideEffect { showNow() }
    TicketColumn(modifier) {
        TicketHeader(form.code, form.name)
        if (form.order == null) {
            SideSwitch(form.side, form.canEdit, onSideChange)
        } else {
            OrderLine(form.order)
        }
        NumberField(
            field = priceField,
            input = form.price,
            canEdit = form.canEdit,
            label = stringResource(R.string.trade_price),
            downLabel = stringResource(R.string.trade_price_down),
            upLabel = stringResource(R.string.trade_price_up),
            imeAction = ImeAction.Next,
            onType = onPriceType,
            onStep = onPriceStep,
            isAmend = form.order != null,
        )
        NumberField(
            field = lotsField,
            input = form.lots,
            canEdit = form.canEdit,
            label = stringResource(R.string.trade_lots),
            downLabel = stringResource(R.string.trade_lots_down),
            upLabel = stringResource(R.string.trade_lots_up),
            imeAction = ImeAction.Done,
            onType = onLotsType,
            onStep = onLotsStep,
            isAmend = form.order != null,
        )
        PercentButtons(enabled = form.canEdit && form.canUsePercent) { percent ->
            lotsField.show(onPercentClick(percent))
        }
        TicketSummary(form)
        val colors = MaterialTheme.colorScheme
        form.message?.let {
            Notice(
                text = it.text(),
                color = colors.errorContainer,
                contentColor = colors.onErrorContainer,
                spoken = it.text(forTalkBack = true),
            )
        }
        // An order that is on its way or placed does not wait for the connection.
        if (form.canEdit && !form.isLinkUp) {
            Notice(
                text = stringResource(
                    if (form.order == null) {
                        R.string.trade_link_down
                    } else {
                        R.string.trade_change_link_down
                    },
                ),
                color = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
            )
        }
        if (form.isUnchanged) {
            Text(
                text = stringResource(R.string.trade_change_something),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        PlaceButton(form) { if (showNow()) onPlace() }
    }
}

@Composable
internal fun TicketColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier = modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .wrapContentWidth()
        .widthIn(max = MaxContentWidth)
        .padding(LotwiseTheme.spacing.medium),
    verticalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.medium),
    content = content,
)

@Composable
internal fun TicketHeader(code: StockCode, name: String) =
    Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
        Text(code.value, style = MaterialTheme.typography.titleLarge)
        Text(
            text = name,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }

/** The chosen side has a tick, and neither is green or red, because those two mean up and down. */
@Composable
private fun SideSwitch(side: Side, enabled: Boolean, onSideChange: (Side) -> Unit) {
    val colors = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Side.entries.forEachIndexed { index, choice ->
            val (container, content) = when (choice) {
                Side.Buy -> colors.primaryContainer to colors.onPrimaryContainer
                Side.Sell -> colors.tertiaryContainer to colors.onTertiaryContainer
            }
            SegmentedButton(
                selected = choice == side,
                onClick = { onSideChange(choice) },
                shape = SegmentedButtonDefaults.itemShape(index, Side.entries.size),
                modifier = Modifier.heightIn(min = MinTouchSize),
                enabled = enabled,
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = container,
                    activeContentColor = content,
                ),
                label = { Text(stringResource(choice.label)) },
            )
        }
    }
}

/** All in one line, or two by two where the text is too large for that. */
@Composable
private fun PercentButtons(enabled: Boolean, onClick: (Int) -> Unit) {
    val gap = Arrangement.spacedBy(LotwiseTheme.spacing.small)
    BoxWithConstraints {
        val minWidth = MaterialTheme.typography.labelLarge.fontSize.inDp() * MIN_PERCENT_WIDTH
        val inOneLine = maxWidth >= (minWidth + gap.spacing) * PERCENTS.size - gap.spacing
        Column(verticalArrangement = gap) {
            PERCENTS.chunked(if (inOneLine) PERCENTS.size else PERCENTS.size / 2).forEach { line ->
                Row(horizontalArrangement = gap) {
                    line.forEach { PercentButton(it, enabled, onClick, Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun PercentButton(
    percent: Int,
    enabled: Boolean,
    onClick: (Int) -> Unit,
    modifier: Modifier,
) {
    val spoken = stringResource(R.string.trade_percent_spoken, "$percent")
    OutlinedButton(
        onClick = { onClick(percent) },
        modifier = modifier.heightIn(min = MinTouchSize),
        enabled = enabled,
        contentPadding = PaddingValues(LotwiseTheme.spacing.extraSmall),
    ) {
        Text(
            text = stringResource(R.string.trade_percent, "$percent"),
            modifier = Modifier.semantics { contentDescription = spoken },
        )
    }
}

/** Why the order is not placed. TalkBack reads it as soon as it appears. */
@Composable
private fun Notice(text: String, color: Color, contentColor: Color, spoken: String = text) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.small,
        color = color,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(LotwiseTheme.spacing.medium),
            horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small),
        ) {
            AlertIcon()
            Text(
                text = text,
                modifier = Modifier.semantics { contentDescription = spoken },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun PlaceButton(form: TicketContent.Form, onClick: () -> Unit) {
    val lots = Lots(form.lots.digits.toNumber())
    val change = if (form.order == null) null else stringResource(R.string.trade_change_order)
    val spoken = change ?: form.side.orderText(lots, forTalkBack = true)
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = form.canPlace,
        colors = when (form.side) {
            Side.Buy -> ButtonDefaults.buttonColors()

            Side.Sell -> ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.tertiary,
                contentColor = MaterialTheme.colorScheme.onTertiary,
            )
        },
    ) {
        Text(
            text = change ?: form.side.orderText(lots),
            modifier = Modifier.semantics { contentDescription = spoken },
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@PreviewLightDark
@Composable
private fun TicketFormPreview() = LotwiseTheme {
    val form = TicketContent.Form(
        code = StockCode("BANKA"),
        name = "Banka Company",
        side = Side.Buy,
        price = NumberInput("1000", persistentListOf(), canStepDown = true, canStepUp = true),
        lots = NumberInput("10", persistentListOf(), canStepDown = true, canStepUp = true),
        canUsePercent = true,
        amounts = Amounts(Rupiah(1_000_000), Rupiah(1_500), Rupiah(1_001_500)),
        funds = Funds.Cash(Rupiah(100_000_000), Rupiah(0)),
        isLinkUp = true,
        canEdit = true,
        message = null,
    )
    Surface {
        TicketForm(form, {}, { it }, { "" }, { it }, { "" }, { "" }, {}, { "1000" }, { "10" })
    }
}
