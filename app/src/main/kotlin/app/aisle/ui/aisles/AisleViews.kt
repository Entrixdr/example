package app.aisle.ui.aisles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.core.itemKey
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton

internal const val WHICH_AISLE = "Which aisle are you in?"

/** Longer ones do not fit on a button that takes half the width. */
private const val SHORT_NAME = 10

/** Where the user is, small, and one tap from the other aisles. */
@Composable
fun AisleButton(
    choice: AisleChoice,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val name = choice.aisle?.name
    Surface(
        onClick,
        modifier.semantics { contentDescription = if (name == null) "Which aisle?" else "You are in $name. Change the aisle" },
        shape = MaterialTheme.shapes.extraLarge,
        color = color,
        contentColor = contentColor,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name ?: "Which aisle?", Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
        }
    }
}

@Composable
fun AisleSheets(choice: AisleChoice, actions: AisleActions) {
    if (choice.isOpen) AisleSheet(WHICH_AISLE, actions::close) { Aisles(choice, actions) }
}

/** The places of the shop, the one that probably comes next, and a field for any other. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.Aisles(choice: AisleChoice, actions: AisleActions) {
    if (choice.aisles.isNotEmpty()) {
        FlowRow(
            Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (aisle in choice.aisles) AislePlate(aisle.name, aisle.id == choice.aisle?.id) { actions.choose(aisle) }
        }
    }
    val isThere = choice.aisles.any { itemKey(it.name) == itemKey(choice.next) }
    MainButton(if (isThere) "Next: ${choice.next}" else "Add ${choice.next}", { actions.goTo(choice.next) }, Modifier.fillMaxWidth())
    var name by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        name,
        { name = it },
        Modifier.fillMaxWidth(),
        label = { Text("Another name, such as Freezers") },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { actions.goTo(name) },
    )
    if (name.isNotBlank()) MainButton("I am in ${name.trim()}", { actions.goTo(name) }, Modifier.fillMaxWidth())
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SideButton("Leave it out", actions::leaveOut, Modifier.fillMaxWidth())
        Text(
            "Products are then found without their aisle.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AislePlate(name: String, isHere: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        Modifier.clip(MaterialTheme.shapes.medium).selectable(isHere, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = if (isHere) scheme.primary else scheme.secondaryContainer,
        contentColor = if (isHere) scheme.onPrimary else scheme.onSecondaryContainer,
    ) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** Several products in a row were from another aisle. The app does not decide where the user is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AisleQuestion(choice: AisleChoice, actions: AisleActions, modifier: Modifier = Modifier) {
    val there = choice.question ?: return
    val here = choice.aisle ?: return
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }) {
                Text("Are you in ${there.name} now?", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text("The last products were there before.", style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val width = if (maxOf(there.name.length, here.name.length) > SHORT_NAME) Modifier.fillMaxWidth() else Modifier.weight(1f)
                MainButton("Yes, ${there.name}", actions::movedOn, width)
                SideButton("No, still ${here.name}", actions::stillHere, width)
            }
        }
    }
}
