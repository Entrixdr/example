package app.aisle.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import app.aisle.core.formatCents
import kotlin.math.abs

/** A price set like a shelf tag: large units with raised cents. Screen readers hear the plain price. */
@Composable
fun PriceText(
    cents: Long,
    modifier: Modifier = Modifier,
    symbol: String = LocalCurrency.current,
    style: TextStyle = MaterialTheme.typography.headlineMedium,
    color: Color = LocalContentColor.current,
    prefix: String = "",
) {
    val spoken = prefix + formatCents(cents, symbol)
    val small = style.copy(fontSize = style.fontSize * 0.55f, lineHeight = style.fontSize * 0.6f)
    val raise = with(LocalDensity.current) { (style.fontSize.toPx() * 0.13f).toDp() }
    Row(modifier.clearAndSetSemantics { contentDescription = spoken }, verticalAlignment = Alignment.Top) {
        val sign = if (cents < 0) "-" else ""
        Text(prefix + sign + symbol, Modifier.padding(top = raise, end = 1.dp), color = color, style = small)
        Text((abs(cents) / 100).toString(), color = color, style = style)
        Text(
            (abs(cents) % 100).toString().padStart(2, '0'),
            Modifier.padding(top = raise, start = 1.dp),
            color = color,
            style = small,
        )
    }
}
