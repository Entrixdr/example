package app.aisle.ui.receipt

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.aisle.core.formatCents
import app.aisle.core.itemKey
import app.aisle.core.receipt.ReceiptLine
import app.aisle.ui.components.LocalCurrency
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.NotSaved
import app.aisle.ui.components.PriceText
import app.aisle.ui.components.SideButton
import app.aisle.ui.components.money
import app.aisle.ui.shelf.PriceField
import app.aisle.ui.shelf.shortMoney
import kotlin.math.abs

/** What was charged next to what was expected, worst news first. */
@Composable
fun ReceiptReport(state: ReceiptState, check: ReceiptCheck, actions: ReceiptActions, onBack: () -> Unit) {
    val symbol = LocalCurrency.current
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TitleBar("Receipt check", onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { Headline(check, symbol) }
            check.mismatch?.let { item { NotAddingUp(it) } }
            if (check.totalCents == null) item { NoTotal(actions::addPhoto) }
            differences("Charged more", check.overcharged, actions) { certain(it, symbol) }
            differences(
                "Worth checking", check.worthChecking, actions,
                note = "Each may be a misread price, an offer, another product or a price that has changed.",
            ) { uncertain(it, symbol) }
            differences("Charged less", check.undercharged, actions) { certain(it, symbol) }
            names(
                "On the receipt, with no price in your trolley",
                check.foundWithoutPrice.map { "${it.name}: ${formatCents(it.line.totalCents, symbol)} for \u201c${it.line.name}\u201d" },
            )
            names("In your trolley but not on the receipt", check.notOnReceipt)
            things("On the receipt but not ticked on your list", check.notTicked)
            // With an empty trolley that would be the whole receipt twice.
            if (check.comparison != Comparison.NOTHING_IN_TROLLEY) things("On the receipt but not on your list", check.notOnList)
            allLines(state, check, actions)
        }
        Afterwards(state, check, actions)
    }
    state.edit?.let { EditSheet(it, actions) }
    if (state.isNotSaved) NotSaved(actions::notSavedSeen)
}

@Composable
private fun Headline(check: ReceiptCheck, symbol: String) = Column(
    Modifier.padding(horizontal = 16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    Arrangement.spacedBy(4.dp),
) {
    val n = check.pricesMatched
    val matched = when (n) {
        0 -> null
        1 -> "1 price matches"
        else -> "$n prices match"
    }
    val (title, more) = when {
        check.comparison == Comparison.NOTHING_IN_TROLLEY -> "Nothing to compare" to "Your trolley is empty. This is what the receipt says."
        check.comparison == Comparison.NO_PRICES -> "No prices to compare" to "The things in your trolley had no price yet. This is what the receipt says."
        check.overcharged.isNotEmpty() -> "Charged ${shortMoney(check.overchargedCents, symbol)} more" to
            listOfNotNull("On ${things(check.overcharged.size)}, compared with the shelf", matched).joinToString(". ") + "."
        check.worthChecking.isNotEmpty() -> "${things(check.worthChecking.size)} worth checking" to matched?.plus(".")
        check.undercharged.isNotEmpty() -> "Charged ${shortMoney(check.underchargedCents, symbol)} less" to
            listOfNotNull("On ${things(check.undercharged.size)}, compared with the shelf", matched).joinToString(". ") + "."
        matched != null -> matched to null
        check.foundWithoutPrice.isNotEmpty() -> "No prices to compare" to "What was found on the receipt had no price in your trolley."
        else -> "Nothing to compare" to "None of the lines could be matched to your trolley."
    }
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
    more?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
    val without = check.trolleyWithoutPrice
    val sums = listOfNotNull(
        check.totalCents?.let { "Receipt ${formatCents(it, symbol)}" },
        if (check.comparison == Comparison.DONE) "Trolley ${formatCents(check.trolleyCents, symbol)}" + (if (without > 0) ", $without without a price" else "") else null,
    )
    sums.forEach { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleLarge) }
}

private fun things(n: Int) = if (n == 1) "1 thing" else "$n things"

@Composable
private fun NotAddingUp(mismatch: Mismatch) = Note(
    "The lines add up to ${money(mismatch.linesCents)}, but the receipt says ${money(mismatch.printedCents)}. A line may have been misread or missed.",
)

@Composable
private fun NoTotal(onAddPhoto: () -> Unit) = Column {
    Note("No total was read. If the end of the receipt is missing, add a photo of it.")
    TextButton(onAddPhoto, Modifier.padding(horizontal = 4.dp).heightIn(min = 48.dp)) { Text("Add another photo", style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun Note(text: String) = Text(
    text,
    Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
)

@Composable
private fun Heading(text: String, note: String? = null) = Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 4.dp)) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
}

/** A difference in words. [amount] stands out next to it when it is a fact. */
private class Told(val name: String, val text: String, val amount: String?, val isWorse: Boolean)

private fun certain(d: Difference, symbol: String): Told {
    val more = d.differenceCents > 0
    val count = if (d.quantity > 1) " for ${d.quantity}" else ""
    return Told(
        d.name,
        "Charged ${formatCents(d.chargedCents, symbol)}$count, shelf said ${formatCents(d.expectedCents, symbol)}" +
            // Whoever is shown this at the till has to find the line.
            if (itemKey(d.nameOnReceipt) == itemKey(d.name)) "" else ". On the receipt it is \u201c${d.nameOnReceipt}\u201d.",
        shortMoney(abs(d.differenceCents), symbol) + if (more) " more" else " less",
        more,
    )
}

private fun uncertain(d: Difference, symbol: String): Told {
    val expected = formatCents(d.expectedCents, symbol)
    val count = if (d.quantity > 1) " for ${d.quantity}" else ""
    return Told(
        d.name,
        "The receipt has \u201c${d.nameOnReceipt}\u201d at ${formatCents(d.chargedCents, symbol)}$count. " +
            if (d.isFromLastTime) "It was $expected last time." else "Your list says $expected.",
        null,
        false,
    )
}

private fun LazyListScope.differences(title: String, all: List<Difference>, actions: ReceiptActions, note: String? = null, tell: (Difference) -> Told) {
    if (all.isEmpty()) return
    item { Heading(title, note) }
    itemsIndexed(all) { i, difference ->
        val told = tell(difference)
        val index = difference.lineIndex
        Row(
            Modifier.fillMaxWidth()
                .then(if (index != null) Modifier.clickable(role = Role.Button, onClickLabel = "correct the line") { actions.editLine(index) } else Modifier)
                .semantics(mergeDescendants = true) {}
                .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.Bottom) {
                    Text(told.name, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleMedium)
                    told.amount?.let {
                        Text(it, color = if (told.isWorse) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                    }
                }
                Text(told.text, style = MaterialTheme.typography.bodyMedium)
            }
            if (index != null) EditMark()
        }
        if (i < all.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
    }
}

@Composable
private fun EditMark() = Icon(Icons.Filled.Edit, contentDescription = null, Modifier.padding(start = 12.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)

private fun LazyListScope.names(title: String, names: List<String>) {
    if (names.isEmpty()) return
    item { Heading(title) }
    itemsIndexed(names) { _, name -> Text(name, Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyLarge) }
}

private fun LazyListScope.things(title: String, lines: List<ReceiptLine>) {
    if (lines.isEmpty()) return
    item { Heading(title) }
    itemsIndexed(lines) { _, line -> LineRow(line, Modifier.semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 6.dp)) }
}

@Composable
private fun LineRow(line: ReceiptLine, modifier: Modifier, isEditable: Boolean = false) = Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(if (line.quantity > 1) "${line.name} × ${line.quantity}" else line.name, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyLarge)
    PriceText(line.totalCents, style = MaterialTheme.typography.titleLarge)
    if (isEditable) EditMark()
}

private fun LazyListScope.allLines(state: ReceiptState, check: ReceiptCheck, actions: ReceiptActions) {
    item { Heading("Everything that was read", "Tap a line to correct its price or take it out.") }
    state.removed?.let { removed ->
        item {
            FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Text("${removed.line.name} was taken out", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
                TextButton(actions::putLineBack, Modifier.heightIn(min = 56.dp)) { Text("Put it back", style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
    itemsIndexed(check.lines) { i, line ->
        LineRow(
            line,
            Modifier.clickable(role = Role.Button, onClickLabel = "correct the line") { actions.editLine(i) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            isEditable = true,
        )
        if (i < check.lines.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
    }
}

/** Keeping the prices first, then finishing the trip. */
@Composable
private fun Afterwards(state: ReceiptState, check: ReceiptCheck, actions: ReceiptActions) {
    val canUse = !state.isBusy
    if (state.savedPrices == null && check.toSave.isNotEmpty()) {
        val n = check.toSave.size
        return Buttons {
            Text((if (n == 1) "1 price" else "$n prices") + " to keep for next time, as charged on the receipt.", style = MaterialTheme.typography.bodyLarge)
            MainButton("Use these prices", actions::usePrices, Modifier.fillMaxWidth(), canUse)
            SideButton("Don\u2019t keep them", actions::skipPrices, Modifier.fillMaxWidth(), canUse)
        }
    }
    if (check.comparison == Comparison.NOTHING_IN_TROLLEY) return
    val kept = when (val n = state.savedPrices) {
        null -> null
        0 -> "No prices kept."
        1 -> "1 price kept."
        else -> "$n prices kept."
    }
    val left = when (check.stillOnList) {
        0 -> null
        1 -> "1 thing left on your list."
        else -> "${check.stillOnList} things left on your list."
    }
    Buttons {
        listOfNotNull(kept, left).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(" "), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge)
        }
        if (left == null) {
            MainButton("Finish the trip", { actions.finishTrip(true) }, Modifier.fillMaxWidth(), canUse)
        } else {
            MainButton("Finish, keep ${check.stillOnList} for next time", { actions.finishTrip(true) }, Modifier.fillMaxWidth(), canUse)
            SideButton("Finish and clear the list", { actions.finishTrip(false) }, Modifier.fillMaxWidth(), canUse)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditSheet(edit: LineEdit, actions: ReceiptActions) = ModalBottomSheet(
    onDismissRequest = actions::cancelEdit,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = MaterialTheme.colorScheme.background,
) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp), Arrangement.spacedBy(12.dp)) {
        Text(edit.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        PriceField(
            edit.price, actions::setLinePrice, edit.isUnreadable, Modifier.fillMaxWidth(),
            label = if (edit.quantity > 1) "Price for all ${edit.quantity}" else "Price on the receipt",
        )
        MainButton("Save the price", actions::saveLine, Modifier.fillMaxWidth())
        SideButton("Take this line out", actions::removeLine, Modifier.fillMaxWidth())
    }
}
