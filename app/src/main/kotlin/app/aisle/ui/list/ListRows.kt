package app.aisle.ui.list

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.aisle.core.CartMath
import app.aisle.data.ListItem
import app.aisle.ui.components.PriceText
import app.aisle.ui.components.money
import app.aisle.ui.theme.TagFont
import kotlinx.coroutines.delay

@Composable
internal fun ListRows(ready: ListState.Ready, isNarrow: Boolean, actions: ListActions) {
    val list = rememberLazyListState()
    var glowing by remember { mutableStateOf(emptySet<Long>()) }
    // Walking order may put a new item anywhere, so show where it went.
    val target = ready.toGet.indexOfFirst { it.id in ready.added }
    LaunchedEffect(ready.added, target >= 0) {
        if (target < 0) return@LaunchedEffect
        glowing = ready.added
        if (list.layoutInfo.visibleItemsInfo.none { it.key == ready.toGet[target].id }) {
            list.animateScrollToItem((target - 1).coerceAtLeast(0))
        }
        actions.addedShown()
    }
    LaunchedEffect(glowing) {
        delay(GLOW_MILLIS)
        glowing = emptySet()
    }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        when {
            ready.isEmpty -> item(key = "empty") { EmptyList(Modifier.animateItem()) }
            ready.isAllPicked -> item(key = "done") { Everything(Modifier.animateItem()) }
        }
        items(ready.toGet, key = { it.id }) { item ->
            ToGetRow(item, isNarrow, isNew = item.id in glowing, actions, Modifier.animateItem())
        }
        if (ready.trolley.isNotEmpty()) {
            item(key = "trolley") { TrolleyHeading(ready, actions, Modifier.animateItem()) }
            if (ready.isTrolleyOpen) {
                items(ready.trolley, key = { it.id }) { item ->
                    TrolleyRow(item, isNarrow, isOpen = item.id == ready.pad?.item?.id, actions, Modifier.animateItem())
                }
            }
        }
    }
}

private const val GLOW_MILLIS = 1_800L

@Composable
private fun EmptyList(modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Your list is empty", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Type what you need at the bottom. “2 milk” adds two, and you can paste a whole list at once.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Everything(modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("That’s everything", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(
            "All of it is in the trolley.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The whole row ticks: it is what gets tapped most, with a thumb, while walking. */
@Composable
private fun ToGetRow(item: ListItem, isNarrow: Boolean, isNew: Boolean, actions: ListActions, modifier: Modifier) {
    val background by animateColorAsState(
        if (isNew) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, tween(400), label = "new",
    )
    val spoken = spoken(item)
    Row(modifier.fillMaxWidth().background(background), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(onClickLabel = "put in the trolley", role = Role.Checkbox) { actions.tick(item.id) }
                .semantics {
                    contentDescription = spoken
                    toggleableState = ToggleableState.Off
                    stateDescription = "to get"
                    customActions = editAndDelete(item, actions)
                }
                .heightIn(min = 60.dp).padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(28.dp).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
            ItemText(item, isNarrow, isDone = false)
        }
        EditButton(item, actions)
    }
}

@Composable
private fun TrolleyHeading(ready: ListState.Ready, actions: ListActions, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().padding(top = 12.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(
                onClickLabel = if (ready.isTrolleyOpen) "hide what is in the trolley" else "show what is in the trolley",
                role = Role.Button,
                onClick = actions.toggleTrolley,
            )
            .semantics {
                heading()
                stateDescription = if (ready.isTrolleyOpen) "shown" else "hidden"
            }
            .heightIn(min = 56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "In the trolley: ${ready.trolley.size}",
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
        )
        Icon(
            if (ready.isTrolleyOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = null,
        )
    }
}

@Composable
private fun TrolleyRow(item: ListItem, isNarrow: Boolean, isOpen: Boolean, actions: ListActions, modifier: Modifier) {
    val spoken = spoken(item)
    val background = if (isOpen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    Row(modifier.fillMaxWidth().background(background), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ actions.putBack(item.id) }, Modifier.padding(start = 2.dp).size(56.dp)) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = "Put ${item.name} back on the list",
                Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            Modifier.weight(1f)
                .clickable(onClickLabel = "change the price", role = Role.Button) { actions.openPad(item.id) }
                .semantics {
                    contentDescription = spoken
                    stateDescription = "in the trolley"
                    customActions = editAndDelete(item, actions)
                }
                .heightIn(min = 56.dp).padding(top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ItemText(item, isNarrow, isDone = true)
        }
        EditButton(item, actions)
    }
}

@Composable
private fun EditButton(item: ListItem, actions: ListActions) {
    IconButton({ actions.open(ListSheet.EditItem(item.id)) }, Modifier.size(56.dp)) {
        Icon(
            Icons.Outlined.Edit,
            contentDescription = "Change ${item.name}",
            Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.outline,
        )
    }
}

private fun editAndDelete(item: ListItem, actions: ListActions) = listOf(
    CustomAccessibilityAction("Change name or quantity") {
        actions.open(ListSheet.EditItem(item.id))
        true
    },
    CustomAccessibilityAction("Delete") {
        actions.deleteItem(item.id)
        true
    },
)

@Composable
private fun ItemText(item: ListItem, isNarrow: Boolean, isDone: Boolean) {
    val cost = CartMath.lineCents(item.quantity, item.priceCents, item.multiBuy)
    if (isNarrow) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NameAndDetail(item, isDone)
            if (cost != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cost(item, cost)
                }
            }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { NameAndDetail(item, isDone) }
            if (cost != null) Column(horizontalAlignment = Alignment.End) { Cost(item, cost) }
        }
    }
}

@Composable
private fun ColumnScope.NameAndDetail(item: ListItem, isDone: Boolean) {
    val quantityStyle = SpanStyle(color = MaterialTheme.colorScheme.primary, fontFamily = TagFont, fontWeight = FontWeight.Bold)
    Text(
        buildAnnotatedString {
            if (item.quantity > 1) withStyle(quantityStyle) { append("${item.quantity} × ") }
            append(item.name)
        },
        style = if (isDone) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
        maxLines = 6,
        overflow = TextOverflow.Ellipsis,
    )
    val detail = listOfNotNull(
        item.multiBuy?.let { "${it.quantity} for ${money(it.totalCents)}" },
        item.priceCents?.takeIf { item.quantity > 1 || item.multiBuy != null }?.let { "${money(it)} each" },
    )
    if (detail.isNotEmpty()) {
        Text(
            detail.joinToString(", "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Last time's price is set lighter and says what it is, because the shelf may say something else today. */
@Composable
private fun Cost(item: ListItem, cents: Long) {
    val isFromLastTime = item.priceIsRemembered
    PriceText(
        cents,
        Modifier.clearAndSetSemantics {},
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = if (isFromLastTime) FontWeight.SemiBold else FontWeight.Bold),
        color = if (isFromLastTime) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )
    if (isFromLastTime) {
        Text("last time", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One row as one sentence: "2 milk, £2.40, £1.20 each, last time’s price". */
@Composable
private fun spoken(item: ListItem): String {
    val cost = CartMath.lineCents(item.quantity, item.priceCents, item.multiBuy)
    return listOfNotNull(
        if (item.quantity > 1) "${item.quantity} ${item.name}" else item.name,
        cost?.let { money(it) } ?: "no price",
        item.multiBuy?.let { "offer ${it.quantity} for ${money(it.totalCents)}" },
        item.priceCents?.takeIf { item.quantity > 1 }?.let { "${money(it)} each" },
        "last time’s price".takeIf { item.priceIsRemembered },
    ).joinToString(", ")
}
