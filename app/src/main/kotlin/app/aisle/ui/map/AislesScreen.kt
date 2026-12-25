package app.aisle.ui.map

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.core.map.Aisle
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.NotSaved
import app.aisle.ui.components.SideButton
import app.aisle.ui.settings.DialogButton

@Composable
fun AislesScreen(container: AppContainer, nav: AisleNav) {
    val model = viewModel { AislesViewModel(container.shopping, container.aisles) }
    val state by model.state.collectAsStateWithLifecycle()
    val actions = remember(model) {
        AislesActions(model::add, model::move, model::startRenaming, model::rename, model::remove, model::notSavedSeen)
    }
    AislesContent(state, nav::back, actions)
}

/**
 * One aisle is picked, and what can be done with it is at the bottom. The buttons stay under the thumb while the aisle moves
 * through the list, which arrows on its row would not.
 */
@Composable
internal fun AislesContent(state: AislesState?, onBack: () -> Unit, actions: AislesActions) {
    var pickedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var isRemoving by rememberSaveable { mutableStateOf(false) }
    val aisles = state?.aisles.orEmpty()
    val picked = aisles.find { it.id == pickedId }
    BackHandler(picked != null) { pickedId = null }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Default.ArrowBack, contentDescription = "Back") }
            Text("Aisles", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        }
        if (state == null) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Quiet(
                if (aisles.isEmpty()) "Give the places in this shop the names people use for them: Aisle 1, Freezers, Butcher. Then every product found can say which one it is in."
                else "Tap one to move, rename or remove it.",
            )
            Column(Modifier.selectableGroup().padding(top = 8.dp)) {
                aisles.forEachIndexed { i, aisle ->
                    key(aisle.id) { AisleLine(aisle, i, isPicked = aisle == picked) { pickedId = if (aisle == picked) null else aisle.id } }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (picked == null) NewAisle(aisles.map { it.name }, onAdd = actions.add)
                else Tools(picked, aisles.indexOf(picked), aisles.lastIndex, actions) { isRemoving = true }
            }
        }
    }
    val renamed = aisles.find { it.id == state?.renaming?.id }
    if (renamed != null) AisleSheet("Rename ${renamed.name}", { actions.startRenaming(null) }) { NewName(renamed, state!!.renaming!!.isTaken, actions.rename) }
    if (picked != null && isRemoving) Remove(picked, { isRemoving = false }) { actions.remove(picked.id) }
    if (state?.isNotSaved == true) NotSaved(actions.notSavedSeen)
}

@Composable
private fun AisleLine(aisle: Aisle, at: Int, isPicked: Boolean, onPick: () -> Unit) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(at, isPicked) { if (isPicked) view.bringIntoView() }
    Row(
        Modifier.fillMaxWidth().bringIntoViewRequester(view)
            .background(if (isPicked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
            .selectable(isPicked, role = Role.RadioButton, onClick = onPick)
            .heightIn(min = 56.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(isPicked, onClick = null)
        Text(aisle.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Tools(aisle: Aisle, at: Int, last: Int, actions: AislesActions, onRemove: () -> Unit) = BoxWithConstraints {
    val move: @Composable (Modifier) -> Unit = { each ->
        SideButton("Move up", { actions.move(aisle.id, -1) }, each, enabled = at > 0)
        SideButton("Move down", { actions.move(aisle.id, 1) }, each, enabled = at < last)
    }
    val change: @Composable (Modifier) -> Unit = { each ->
        SideButton("Rename", { actions.startRenaming(aisle.id) }, each)
        SideButton("Remove", onRemove, each)
    }
    val gap = Arrangement.spacedBy(8.dp)
    if (maxWidth >= 560.dp * LocalDensity.current.fontScale) {
        Row(horizontalArrangement = gap) {
            move(Modifier.weight(1f))
            change(Modifier.weight(1f))
        }
    } else {
        Column(verticalArrangement = gap) {
            Row(horizontalArrangement = gap) { move(Modifier.weight(1f)) }
            Row(horizontalArrangement = gap) { change(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun NewName(aisle: Aisle, isTaken: Boolean, onDone: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(aisle.name) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    OutlinedTextField(
        text,
        { text = it },
        Modifier.fillMaxWidth().focusRequester(field),
        label = { Text("Name of the aisle") },
        supportingText = if (isTaken) ({ Text("Another aisle has that name. Give this one a different name.", style = MaterialTheme.typography.bodyMedium) }) else null,
        isError = isTaken,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { onDone(text) },
    )
    MainButton("Rename", { onDone(text) }, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
}

@Composable
private fun Remove(aisle: Aisle, onClose: () -> Unit, onRemove: () -> Unit) {
    AlertDialog(
        onClose,
        title = { Text("Remove ${aisle.name}?", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Text(
                "What was seen there can still be found, but no longer says which aisle it is in. This cannot be undone.",
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = {
            DialogButton("Remove") {
                onClose()
                onRemove()
            }
        },
        dismissButton = { DialogButton("Keep it", onClose) },
    )
}
