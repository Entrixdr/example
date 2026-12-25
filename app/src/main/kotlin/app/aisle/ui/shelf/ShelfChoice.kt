package app.aisle.ui.shelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.aisle.core.formatCents
import app.aisle.ui.components.LocalCurrency
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.PriceText
import app.aisle.ui.components.SideButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChoiceSheet(choice: Choice, actions: ShelfActions, onSetUpShop: () -> Unit) = ModalBottomSheet(
    onDismissRequest = actions::dismissChoice,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = MaterialTheme.colorScheme.background,
) { ChoiceContent(choice, actions, onSetUpShop) }

/** What was picked, what it is on the list, and where it should go. */
@Composable
fun ChoiceContent(choice: Choice, actions: ShelfActions, onSetUpShop: () -> Unit, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth()) {
    Column(
        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Name(choice, actions)
        Price(choice, actions)
        when {
            !choice.hasShop -> Text(
                "To add this, first say which shop you are in.",
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            choice.target != null -> OnTheList(choice.target!!, actions)
            else -> Options(choice, actions)
        }
    }
    Column(Modifier.padding(start = 20.dp, top = 12.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val target = choice.target
        if (!choice.hasShop) {
            MainButton("Set up your shop", onSetUpShop, Modifier.fillMaxWidth())
        } else {
            val add = when {
                choice.isOneMore -> "Add one more to the trolley"
                target == null && choice.hasOptions -> "Add to trolley as new"
                else -> "Add to trolley"
            }
            MainButton(add, { actions.addToTrolley(target?.id) }, Modifier.fillMaxWidth(), !choice.isSaving)
            SideButton(if (target != null) "Save the price only" else "Add to list for later", actions::addToList, Modifier.fillMaxWidth(), !choice.isSaving)
        }
    }
}

private val Choice.hasOptions get() = matches.likely.isNotEmpty() || matches.others.isNotEmpty() || matches.same != null

@Composable
private fun Name(choice: Choice, actions: ShelfActions) {
    if (choice.isEditingName) {
        val focus = LocalFocusManager.current
        val problem = when {
            choice.nameIsMissing -> "Type a name first"
            choice.nameIsTaken -> "This name is on your list already. Type another one."
            else -> null
        }
        OutlinedTextField(
            choice.name, actions::setName, Modifier.fillMaxWidth(),
            label = { Text("What is it?") },
            isError = problem != null,
            supportingText = problem?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        )
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(choice.name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            if (choice.target == null) IconButton(actions::editName) { Icon(Icons.Filled.Edit, "Change the name") }
        }
    }
}

@Composable
private fun Price(choice: Choice, actions: ShelfActions) {
    val cents = parsePrice(choice.price)
    val weight = choice.soldPer?.label
    if (weight != null) {
        choice.soldPerCents?.let { Text("${formatCents(it, LocalCurrency.current)} per $weight", style = MaterialTheme.typography.displaySmall) }
        Text("That is not the price of what you take. If it has a sticker, type the price on it.", style = MaterialTheme.typography.bodyLarge)
    }
    if (choice.isEditingPrice || cents == null) {
        val label = if (weight == null) "Price for one" else "Price on the sticker"
        PriceField(choice.price, actions::setPrice, choice.priceIsUnreadable, Modifier.fillMaxWidth(), label)
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PriceText(cents, style = MaterialTheme.typography.displaySmall)
            TextButton(actions::editPrice, Modifier.heightIn(min = 56.dp)) { Text("Change price", style = MaterialTheme.typography.labelLarge) }
        }
    }
    if (choice.isDoubtful) {
        Text("This may be misread. Check it against the tag.", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
    }
    choice.offerWords(LocalCurrency.current)?.let {
        Text("Offer: $it", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun Choice.offerWords(symbol: String): String? =
    if (paidFor != null && offerQuantity != null) countOfferText(offerQuantity, paidFor) else offer?.let { offerText(it, symbol) }

@Composable
fun PriceField(value: String, onChange: (String) -> Unit, isUnreadable: Boolean, modifier: Modifier = Modifier, label: String = "Price for one") {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value, onChange, modifier,
        label = { Text(label) },
        prefix = { Text(LocalCurrency.current) },
        isError = isUnreadable,
        supportingText = if (isUnreadable) ({ Text("Type a price like 2.50", style = MaterialTheme.typography.bodySmall) }) else null,
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineSmall,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
    )
}

@Composable
private fun OnTheList(item: ListOption, actions: ShelfActions) = Column {
    Text("Ticks off ${item.words} on your list.", style = MaterialTheme.typography.bodyLarge)
    TextButton(actions::pickAnother, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
        Text("It is something else", style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Options(choice: Choice, actions: ShelfActions) {
    val matches = choice.matches
    val first = listOfNotNull(matches.same) + matches.likely
    if (first.isEmpty() && matches.others.isEmpty()) return
    val shown = if (choice.showsWholeList || first.isEmpty()) first + matches.others else first
    Column {
        Text("Is it something on your list?", Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        shown.forEachIndexed { i, item ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable(enabled = !choice.isSaving, role = Role.Button, onClickLabel = "tick off") { actions.addToTrolley(item.id) }
                    .heightIn(min = 56.dp).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item.words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text("Tick off", Modifier.padding(start = 12.dp), MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            if (i < shown.lastIndex) HorizontalDivider()
        }
        val hidden = first.size + matches.others.size - shown.size
        if (hidden > 0) {
            TextButton(actions::showWholeList, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
                Text("Show the rest of the list ($hidden)", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private val ListOption.words get() = if (quantity > 1) "$name × $quantity" else name
