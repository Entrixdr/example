package app.aisle.ui.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.core.CartTotals
import app.aisle.ui.components.LocalCurrency
import app.aisle.ui.components.PriceText
import app.aisle.ui.components.money
import kotlin.math.roundToInt

/** Shop, what is left and what it comes to. The figures slide away while the list is scrolled down. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListHeader(ready: ListState.Ready, scroll: TopAppBarScrollBehavior, isCompact: Boolean, isNarrow: Boolean, actions: ListActions) {
    val isSlidAway by remember(scroll) { derivedStateOf { scroll.state.collapsedFraction > 0.7f } }
    val hasFigures = !ready.isEmpty
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).statusBarsPadding()) {
        ShopBar(ready, showTotal = hasFigures && (isCompact || isSlidAway), actions)
        if (hasFigures && !isCompact) SlidingAway(scroll) { Figures(ready, isNarrow) }
        if (hasFigures) OverLimit(ready.totals, isNarrow)
        if (hasFigures && (isCompact || isSlidAway)) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlidingAway(scroll: TopAppBarScrollBehavior, content: @Composable () -> Unit) {
    Layout({ Box { content() } }, Modifier.clipToBounds()) { measurables, constraints ->
        val whole = measurables.single().measure(constraints.copy(minHeight = 0))
        scroll.state.heightOffsetLimit = -whole.height.toFloat()
        val shown = (whole.height + scroll.state.heightOffset).roundToInt().coerceIn(0, whole.height)
        layout(whole.width, shown) { whole.place(0, shown - whole.height) }
    }
}

@Composable
private fun ShopBar(ready: ListState.Ready, showTotal: Boolean, actions: ListActions) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(onClickLabel = "change shop", role = Role.Button) { actions.open(ListSheet.Shops) }
                .semantics { heading() }
                .heightIn(min = 56.dp).padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                ready.shop.name,
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        if (showTotal) {
            val spoken = "${money(ready.totals.inCartCents)} in the trolley"
            PriceText(
                ready.totals.inCartCents,
                Modifier.padding(horizontal = 8.dp).semantics { contentDescription = spoken },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Menu(ready, actions)
    }
}

@Composable
private fun Menu(ready: ListState.Ready, actions: ListActions) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton({ isOpen = true }, Modifier.size(56.dp)) { Icon(Icons.Default.MoreVert, contentDescription = "Menu") }
        DropdownMenu(isOpen, { isOpen = false }) {
            @Composable
            fun Choice(text: String, enabled: Boolean = true, note: String? = null, onClick: () -> Unit) = DropdownMenuItem(
                text = {
                    Column {
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                        note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                onClick = {
                    isOpen = false
                    onClick()
                },
                modifier = Modifier.heightIn(min = 56.dp),
                enabled = enabled,
            )
            Choice("Finish trip", enabled = !ready.isEmpty) { actions.open(ListSheet.FinishTrip) }
            val isPicked = ready.trolley.isNotEmpty()
            Choice("Check receipt", isPicked, if (isPicked) null else "Tick what you bought first", actions.checkReceipt)
            Choice("Settings", onClick = actions.openSettings)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Figures(ready: ListState.Ready, isNarrow: Boolean) {
    val totals = ready.totals
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!isNarrow) {
                Figure("To get", Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text("${ready.toGet.size}", style = MaterialTheme.typography.headlineMedium)
                }
            }
            Figure(if (isNarrow) "Trolley" else "In the trolley", Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                PriceText(totals.inCartCents, color = MaterialTheme.colorScheme.primary)
            }
            Figure((if (isNarrow) "Till, about" else "At the till, about") + if (LocalCurrency.current == "$") ", before tax" else "") {
                if (totals.projectedCents == 0L && ready.withoutPrice > 0) {
                    Text("No prices yet", style = MaterialTheme.typography.titleLarge)
                } else {
                    PriceText(totals.projectedCents)
                }
            }
        }
        val notes = listOfNotNull("${ready.toGet.size} to get.".takeIf { isNarrow }, withoutPrice(ready), withinLimit(totals))
        if (notes.isNotEmpty()) {
            Text(
                notes.joinToString(" "),
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Figure(label: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        value()
    }
}

private fun withoutPrice(ready: ListState.Ready): String? = when (ready.withoutPrice) {
    0 -> null
    1 -> "1 has no price."
    else -> "${ready.withoutPrice} have no price."
}

@Composable
private fun withinLimit(totals: CartTotals): String? {
    val limit = totals.limitCents ?: return null
    return when {
        totals.overLimitCents > 0 -> null
        totals.projectedOverLimitCents > 0 ->
            "The whole list goes ${money(totals.projectedOverLimitCents)} over your ${money(limit)} limit."
        else -> "${money(limit - totals.inCartCents)} left of ${money(limit)}."
    }
}

/** Stays in view when the figures slide away: it is the one thing that should stop someone. */
@Composable
private fun OverLimit(totals: CartTotals, isNarrow: Boolean) {
    val limit = totals.limitCents?.takeIf { totals.overLimitCents > 0 } ?: return
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Warning, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.error)
        Text(
            "${money(totals.overLimitCents)} over your " + if (isNarrow) "limit" else "${money(limit)} limit",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.error,
        )
    }
}
