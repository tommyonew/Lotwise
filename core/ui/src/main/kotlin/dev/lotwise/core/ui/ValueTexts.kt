package dev.lotwise.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.em
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.Rupiah

/** `▲ +1,25%` in the colour for up. TalkBack says "up 1.25 percent". */
@Composable
fun ChangeText(
    change: PriceChange,
    modifier: Modifier = Modifier,
    color: Color = LotwiseTheme.prices.of(change.direction),
    style: TextStyle = LocalTextStyle.current,
) {
    val spoken = change.spoken()
    val arrow = when (change.direction) {
        PriceDirection.Up -> "▲ "
        PriceDirection.Down -> "▼ "
        PriceDirection.Unchanged -> ""
    }
    Text(
        text = buildAnnotatedString {
            // The arrow comes from a font with higher lines. Smaller, it leaves the line as it is.
            withStyle(SpanStyle(fontSize = 0.75.em)) { append(arrow) }
            append(change.format())
        },
        modifier = modifier.semantics { contentDescription = spoken },
        color = color,
        style = style,
    )
}

/**
 * `Rp1.001.500`, and with [signed] `+Rp1.001.500`. TalkBack says "1,001,500 rupiah".
 *
 * An amount that is too long for one line gets smaller, down to half the size of the [style]. One
 * that is still too long ends with dots, so give it the width that it needs.
 */
@Composable
fun RupiahText(
    amount: Rupiah,
    modifier: Modifier = Modifier,
    signed: Boolean = false,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
) {
    val spoken = if (signed) amount.spokenSigned() else amount.spoken()
    Text(
        text = if (signed) amount.formatSigned() else amount.format(),
        modifier = modifier.semantics { contentDescription = spoken },
        color = color,
        // An amount that is broken into two lines looks like two amounts.
        autoSize = TextAutoSize.StepBased(
            minFontSize = style.fontSize / 2,
            maxFontSize = style.fontSize,
        ),
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        style = style,
    )
}

@PreviewLightDark
@Composable
private fun ChangeTextPreview() = LotwiseTheme {
    Surface {
        Column {
            ChangeText(PriceChange(last = Price(810), reference = Price(800)))
            ChangeText(PriceChange(last = Price(995), reference = Price(1_000)))
            ChangeText(PriceChange(last = Price(1_000), reference = Price(1_000)))
        }
    }
}

@PreviewLightDark
@Composable
private fun RupiahTextPreview() = LotwiseTheme {
    Surface { RupiahText(Rupiah(1_001_500)) }
}
