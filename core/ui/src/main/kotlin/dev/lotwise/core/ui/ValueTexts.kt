package dev.lotwise.core.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import dev.lotwise.core.model.Rupiah

@Composable
fun ChangeText(
    change: PriceChange,
    modifier: Modifier = Modifier,
    color: Color = LotwiseTheme.prices.of(change.direction),
    style: TextStyle = LocalTextStyle.current,
) {
    TODO()
}

@Composable
fun RupiahText(
    amount: Rupiah,
    modifier: Modifier = Modifier,
    signed: Boolean = false,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
) {
    TODO()
}
