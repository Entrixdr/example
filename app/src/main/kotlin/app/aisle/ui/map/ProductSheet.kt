package app.aisle.ui.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.aisle.core.map.AisleNames
import app.aisle.core.map.Found
import app.aisle.core.map.SeenPlace
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.NotSaved
import app.aisle.ui.components.SideButton

/** What the search opens over the map. [ready] is null while there is none. */
@Composable
internal fun FindSheets(find: Find, ready: MapState.Ready?, actions: MapActions) {
    val state = find.state
    val chosen = state.chosen?.takeIf { it.isOpen }
    when {
        chosen != null -> AisleSheet(chosen.name.orEmpty(), find.actions.closeChosen, Modifier.heightIn(max = mostOfTheScreen())) { ProductPage(chosen, find, ready, actions) }
        state.adding != null -> AisleSheet("Where did you see it?", { find.actions.startAdding(null) }) { WhereIsIt(state.adding, state, find.actions) }
    }
    if (state.isNotSaved) NotSaved(find.actions.notSavedSeen)
}

/** On an upright phone the section that is lit up stays in view above the sheet. */
@Composable
private fun mostOfTheScreen() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }.let { if (it >= 600.dp) it * COVERED else it }

/** What the sheet leaves free at the top of the window, in pixels. Nothing on a phone on its side. */
@Composable
internal fun freeAboveSheet(): Float = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height.toDp() - mostOfTheScreen() - HandleHeight).toPx() }.coerceAtLeast(0f)

private const val COVERED = 0.56f
private val HandleHeight = 48.dp

@Composable
private fun ProductPage(chosen: Chosen, find: Find, ready: MapState.Ready?, actions: MapActions) {
    val found = chosen.found
    val state = find.state
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (place in chosen.places) key(place.aisle?.id) { PlaceSeen(place, state) { find.actions.takeOut(found!!, place.aisle) } }
        for (taken in chosen.taken) {
            Row(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                Text("${takenFrom(taken.aisle)}.", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                SmallButton("Undo", "Undo. Put ${taken.name} back") { find.actions.putBack(taken) }
            }
        }
    }
    if (found == null || chosen.places.isEmpty()) return
    val stop = ready?.stop(chosen.places.first().sectionId)
    if (state.listed.isEmpty()) {
        SideButton("Add to your list", { actions.add(found.name) }, Modifier.fillMaxWidth())
    } else {
        Column {
            Heading("On your list")
            for (item in state.listed) key(item.id) { TickRow(item, null, actions) }
        }
    }
    Correction(found, find.actions)
    // While there is a map, whoever looks for the light on it has to know that there is none.
    if (stop == null && ready?.stops?.isNotEmpty() == true) Quiet("This place is not drawn on the map.")
    if (stop != null) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(stop.section.label, style = MaterialTheme.typography.headlineSmall)
        SectionProducts(stop, ready, actions, { find.actions.choose(it.itemKeys) }, except = found.itemKeys)
    }
}

@Composable
private fun PlaceSeen(place: SeenPlace, state: FindState, onGone: () -> Unit) {
    Column {
        AisleSign(place, isOnlyClose = false)
        Column(Modifier.padding(top = 6.dp)) {
            place.nextTo()?.let { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = if (place.aisle == null) FontWeight.SemiBold else null) }
            SeenLine(place.seenInWords(state.nowMillis), place.mayHaveMoved)
        }
        SmallButton("Not here any more", place.aisle?.let { "Not in ${it.name} any more" } ?: "Not here any more", InLine, onGone)
    }
}

/** Lines the words of a button up with the text above it. */
private val InLine = Modifier.offset(x = (-12).dp)

/** Labels are misread now and then, and what is on the map under a wrong name is not found. */
@Composable
private fun Correction(found: Found, actions: FindActions) {
    var isOpen by rememberSaveable(found.itemKey) { mutableStateOf(false) }
    if (!isOpen) return SmallButton("Correct its name", "Correct the name ${found.name}", InLine) { isOpen = true }
    var text by rememberSaveable { mutableStateOf(found.name) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    val save = {
        if (text.isNotBlank()) {
            isOpen = false
            if (text.trim() != found.name) actions.rename(found, text)
        }
    }
    NameField(text, { text = it }, "Name of the product", save, Modifier.focusRequester(field))
    MainButton("Save the name", save, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
}

@Composable
private fun NameField(text: String, onType: (String) -> Unit, label: String, onDone: () -> Unit, modifier: Modifier = Modifier) = OutlinedTextField(
    text,
    onType,
    modifier.fillMaxWidth(),
    label = { Text(label) },
    singleLine = true,
    textStyle = MaterialTheme.typography.bodyLarge,
    shape = MaterialTheme.shapes.medium,
    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions { onDone() },
)

/** For someone who knows where it is although the camera never saw it. */
@Composable
private fun WhereIsIt(asked: String, state: FindState, actions: FindActions) {
    var name by rememberSaveable { mutableStateOf(asked.replaceFirstChar(Char::uppercase)) }
    val isNamed = name.isNotBlank()
    NameField(name, { name = it }, "Name of the product", {})
    Column {
        for (row in state.aisles) key(row.aisle.id) { PlaceRow(row.aisle.name, isNamed) { actions.addTo(name, row.aisle.id) } }
        PlaceRow("I do not know which aisle", isNamed) { actions.addTo(name, null) }
    }
    NewAisle(state.aisles.map { it.aisle.name }, enabled = isNamed) { actions.addToNew(name, it) }
}

@Composable
private fun PlaceRow(text: String, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** Offers the next number at once, because most shops count their aisles. Any other name is typed. */
@Composable
internal fun NewAisle(names: List<String>, enabled: Boolean = true, onAdd: (String) -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    val next = remember(names) { AisleNames.next(names, null) }
    val add = { name: String ->
        if (enabled) {
            typed = ""
            onAdd(name)
        }
    }
    val field: @Composable (Modifier) -> Unit = { NameField(typed, { typed = it }, "Another aisle", { if (typed.isNotBlank()) add(typed) }, it) }
    val button: @Composable (Modifier) -> Unit = { SideButton(if (typed.isBlank()) "Add $next" else "Add ${typed.trim()}", { add(typed.ifBlank { next }) }, it, enabled) }
    BoxWithConstraints {
        // On a phone on its side the keyboard leaves room for one line.
        if (maxWidth >= 480.dp * LocalDensity.current.fontScale) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                field(Modifier.weight(1f))
                button(Modifier.weight(1f).padding(top = 8.dp))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                field(Modifier)
                button(Modifier.fillMaxWidth())
            }
        }
    }
}
