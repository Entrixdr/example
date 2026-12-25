package app.aisle.ui.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.data.ListItem
import app.aisle.data.Store
import app.aisle.ui.components.AisleIcons
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton
import app.aisle.ui.components.money

@Composable
internal fun ListSheets(ready: ListState.Ready, actions: ListActions) {
    val close = { actions.open(null) }
    val toShops = { actions.open(ListSheet.Shops) }
    when (val sheet = ready.sheet) {
        null -> Unit
        ListSheet.Shops -> AisleSheet("Shops", close) { Shops(ready, actions) }
        is ListSheet.EditItem -> {
            val item = (ready.toGet + ready.trolley).find { it.id == sheet.id } ?: return
            AisleSheet("Change this item", close) { EditItem(item, actions) }
        }
        ListSheet.FinishTrip -> AisleSheet("Finish this trip?", close) { FinishTrip(ready, actions) }
        ListSheet.AddShop -> AisleSheet("Add a shop", toShops) { ShopName("", "Add and switch to it", actions.addShop) }
        is ListSheet.RenameShop -> {
            val shop = ready.shops.find { it.id == sheet.id } ?: return
            AisleSheet("Rename this shop", toShops) { ShopName(shop.name, "Rename") { actions.renameShop(shop.id, it) } }
        }
        is ListSheet.ChangeShop -> {
            val shop = ready.shops.find { it.id == sheet.id } ?: return
            AisleSheet("Moving on to ${shop.name}?", close) { ChangeShop(ready.shop, shop, actions) }
        }
        is ListSheet.DeleteShop -> ready.shops.find { it.id == sheet.id }?.let { DeleteShop(it, it == ready.shop, actions) }
    }
}

@Composable
private fun ColumnScope.Shops(ready: ListState.Ready, actions: ListActions) {
    Text(
        "Your list comes with you when you switch.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(Modifier.selectableGroup()) {
        for (shop in ready.shops) ShopRow(shop, shop.id == ready.shop.id, canDelete = ready.shops.size > 1, actions)
    }
    SideButton("Add a shop", { actions.open(ListSheet.AddShop) }, Modifier.fillMaxWidth())
}

@Composable
private fun ShopRow(shop: Store, isHere: Boolean, canDelete: Boolean, actions: ListActions) {
    var isMenuOpen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .selectable(isHere, role = Role.RadioButton) { actions.switchShop(shop.id) }
                .heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RadioButton(isHere, onClick = null)
            Text(shop.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton({ isMenuOpen = true }, Modifier.size(56.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Change ${shop.name}")
            }
            DropdownMenu(isMenuOpen, { isMenuOpen = false }) {
                DropdownMenuItem(
                    { Text("Rename", style = MaterialTheme.typography.bodyLarge) },
                    {
                        isMenuOpen = false
                        actions.open(ListSheet.RenameShop(shop.id))
                    },
                    Modifier.heightIn(min = 56.dp),
                )
                if (canDelete) {
                    DropdownMenuItem(
                        { Text("Delete", style = MaterialTheme.typography.bodyLarge) },
                        {
                            isMenuOpen = false
                            actions.open(ListSheet.DeleteShop(shop.id))
                        },
                        Modifier.heightIn(min = 56.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShopName(name: String, action: String, onDone: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    OutlinedTextField(
        text,
        { text = it },
        Modifier.fillMaxWidth().focusRequester(field),
        label = { Text("Name of the shop") },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { if (text.isNotBlank()) onDone(text) },
    )
    MainButton(action, { onDone(text) }, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
}

@Composable
private fun ColumnScope.ChangeShop(from: Store, to: Store, actions: ListActions) {
    Text(
        "You ticked or scanned things at ${from.name}. Moving on ends that trip. What is left on your list comes with you. " +
            "If you were at ${to.name} all along, the shelves you scanned go on its map.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SideButton("Stay at ${from.name}", { actions.open(null) }, Modifier.fillMaxWidth())
        SideButton("No, I was at ${to.name} all along", { actions.correctShop(to.id) }, Modifier.fillMaxWidth())
        MainButton("Yes, moving on", { actions.moveOn(to.id) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DeleteShop(shop: Store, isHere: Boolean, actions: ListActions) {
    AlertDialog(
        { actions.open(ListSheet.Shops) },
        title = { Text("Delete ${shop.name}?", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Text(
                "Its past trips, prices and map are deleted too. This cannot be undone." +
                    if (isHere) " Your list moves to another shop." else "",
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = { DialogButton("Delete") { actions.deleteShop(shop.id) } },
        dismissButton = { DialogButton("Keep it") { actions.open(ListSheet.Shops) } },
    )
}

@Composable
private fun DialogButton(text: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 48.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ColumnScope.EditItem(item: ListItem, actions: ListActions) {
    var name by rememberSaveable(item.id) { mutableStateOf(item.name) }
    var quantity by rememberSaveable(item.id) { mutableIntStateOf(item.quantity) }
    fun save() {
        if (name.isNotBlank()) actions.saveItem(item.id, name, quantity)
    }
    OutlinedTextField(
        name,
        { name = it },
        Modifier.fillMaxWidth(),
        label = { Text("Name") },
        maxLines = 3,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { save() },
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("How many", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        FilledTonalIconButton({ quantity-- }, Modifier.size(56.dp), enabled = quantity > 1) {
            Icon(AisleIcons.Minus, contentDescription = "One fewer")
        }
        Text(
            "$quantity",
            Modifier.widthIn(min = 56.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        FilledTonalIconButton({ quantity++ }, Modifier.size(56.dp), enabled = quantity < MOST) {
            Icon(Icons.Default.Add, contentDescription = "One more")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SideButton("Delete", { actions.deleteItem(item.id) })
        MainButton("Save", ::save, Modifier.weight(1f), enabled = name.isNotBlank())
    }
}

private const val MOST = 99

@Composable
private fun ColumnScope.FinishTrip(ready: ListState.Ready, actions: ListActions) {
    var keep by rememberSaveable { mutableStateOf(true) }
    val inTrolley = if (ready.trolley.isEmpty()) {
        "Nothing is in the trolley."
    } else {
        "${things(ready.trolley.size)} in the trolley, ${money(ready.totals.inCartCents)}" + when (val missing = ready.totals.inCartWithoutPrice) {
            0 -> "."
            1 -> ". 1 of them has no price."
            else -> ". $missing of them have no price."
        }
    }
    Text(inTrolley, style = MaterialTheme.typography.bodyLarge)
    if (ready.toGet.isNotEmpty()) {
        Column {
            Text(
                "Not ticked: " + ready.toGet.joinToString(", ") { it.name },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                Modifier.fillMaxWidth().toggleable(keep, role = Role.Switch) { keep = it }.heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Keep these for next time", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(keep, onCheckedChange = null)
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ready.trolley.isNotEmpty()) SideButton("Check the receipt first", actions.checkReceipt, Modifier.fillMaxWidth())
        MainButton("Finish trip", { actions.finishTrip(keep) }, Modifier.fillMaxWidth())
    }
}
