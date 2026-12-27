package dev.lotwise.feature.trade

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.textSelectionRange
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import dev.lotwise.core.model.OrderProblem
import dev.lotwise.core.ui.LotwiseTheme
import kotlinx.collections.immutable.ImmutableList

/** In multiples of the text size, so that a number of five digits with its dot fits. */
private const val MIN_FIELD_WIDTH = 5

/**
 * A number that the user types, or changes with the button on each side of it. Where the text is too
 * large for that, the buttons are below it. What is wrong with the number comes last.
 *
 * [onType] and [onStep] return the digits that the ticket has after it, and the [field] shows them.
 * The problems of an order that [isAmend] have other texts than those of a new one.
 */
@Composable
internal fun NumberField(
    field: TextFieldState,
    input: NumberInput,
    canEdit: Boolean,
    label: String,
    downLabel: String,
    upLabel: String,
    imeAction: ImeAction,
    onType: (String) -> String,
    onStep: (Step) -> String,
    isAmend: Boolean,
    modifier: Modifier = Modifier,
) {
    val spacing = LotwiseTheme.spacing
    val digits = @Composable { fieldModifier: Modifier ->
        DigitsField(field, input, canEdit, label, imeAction, onType, isAmend, fieldModifier)
    }
    val down = @Composable { buttonModifier: Modifier ->
        val isEnabled = canEdit && input.canStepDown
        val onClick = { field.show(onStep(Step.Down)) }
        StepButton(R.drawable.trade_ic_minus, downLabel, isEnabled, onClick, buttonModifier)
    }
    val up = @Composable { buttonModifier: Modifier ->
        val isEnabled = canEdit && input.canStepUp
        val onClick = { field.show(onStep(Step.Up)) }
        StepButton(R.drawable.trade_ic_plus, upLabel, isEnabled, onClick, buttonModifier)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.small)) {
        BoxWithConstraints {
            val minFieldWidth =
                MaterialTheme.typography.headlineSmall.fontSize.inDp() * MIN_FIELD_WIDTH
            if (maxWidth >= minFieldWidth + (MinTouchSize + spacing.small) * 2) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(spacing.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The label sticks out of the field by half its height. This is the same gap.
                    val labelGap = MaterialTheme.typography.bodySmall.lineHeight.inDp() / 2
                    down(Modifier.padding(top = labelGap))
                    digits(Modifier.weight(1f))
                    up(Modifier.padding(top = labelGap))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
                    digits(Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.small)) {
                        down(Modifier.weight(1f))
                        up(Modifier.weight(1f))
                    }
                }
            }
        }
        ProblemList(input.problems, isAmend)
    }
}

/** Shows the [digits] that the ticket has now, when a button or its order has changed them. */
internal fun TextFieldState.show(digits: String) {
    if (!has(digits)) setTextAndPlaceCursorAtEnd(digits)
}

internal fun TextFieldState.has(digits: String) = text.toString() == digits

@Composable
private fun DigitsField(
    field: TextFieldState,
    input: NumberInput,
    canEdit: Boolean,
    label: String,
    imeAction: ImeAction,
    onType: (String) -> String,
    isAmend: Boolean,
    modifier: Modifier,
) {
    val currentOnType by rememberUpdatedState(onType)
    val problems = input.problems.map { it.text(isAmend, forTalkBack = true) }.joinToString(" ")
    OutlinedTextField(
        state = field,
        modifier = modifier
            .onPreviewKeyEvent { it.isUndoOrRedo }
            .semantics {
                // With the dots, TalkBack would read 1.005 as one and a bit.
                editableText = AnnotatedString(field.text.toString())
                textSelectionRange = field.selection
                if (problems.isNotEmpty()) error(problems)
            },
        readOnly = !canEdit,
        textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
        label = { Text(label) },
        isError = problems.isNotEmpty(),
        inputTransformation = remember { InputTransformation { keepOnly(currentOnType) } },
        outputTransformation = GroupedDigits,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = imeAction,
        ),
        lineLimits = TextFieldLineLimits.SingleLine,
    )
}

/**
 * Changes what was typed to what the ticket keeps of it, before the field shows it. So the field
 * never has another number than the order that a tap sends.
 */
private fun TextFieldBuffer.keepOnly(onType: (String) -> String) {
    val typed = asCharSequence().toString()
    // Only the cursor has moved. The ticket can have another number by now, which comes next.
    if (typed == originalText.toString()) return
    val kept = onType(typed)
    if (kept == typed) return
    // The cursor stays between the same two digits. They are counted from the end, because zeros in
    // front of the number go away before the cursor.
    val behind = typed.drop(selection.end).count { it.digitToIntOrNull() != null }
    replace(0, length, kept)
    placeCursorBeforeCharAt(maxOf(kept.length - behind, 0))
}

/** An undo would change the field without asking the ticket. */
private val KeyEvent.isUndoOrRedo get() = isCtrlPressed && (key == Key.Z || key == Key.Y)

/** Shows `1005` as `1.005`. */
private val GroupedDigits = OutputTransformation {
    for (index in length - 3 downTo 1 step 3) insert(index, ".")
}

@Composable
private fun StepButton(
    @DrawableRes icon: Int,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = MinTouchSize).widthIn(min = MinTouchSize),
        enabled = enabled,
    ) { Icon(painterResource(icon), contentDescription = label) }
}

/** A sign in front of a text in `bodyMedium`, as high as its first line. */
@Composable
internal fun AlertIcon(tint: Color = LocalContentColor.current) = Icon(
    painter = painterResource(R.drawable.trade_ic_alert),
    contentDescription = null,
    modifier = Modifier.size(MaterialTheme.typography.bodyMedium.lineHeight.inDp()),
    tint = tint,
)

/** What is wrong, with a sign in front, so that it does not depend on the colour. */
@Composable
private fun ProblemList(problems: ImmutableList<OrderProblem>, isAmend: Boolean) =
    problems.forEach { problem ->
        Row(horizontalArrangement = Arrangement.spacedBy(LotwiseTheme.spacing.small)) {
            val color = MaterialTheme.colorScheme.error
            AlertIcon(tint = color)
            Text(
                text = problem.text(isAmend),
                // TalkBack reads it as the error of the field.
                modifier = Modifier.semantics { hideFromAccessibility() },
                color = color,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
