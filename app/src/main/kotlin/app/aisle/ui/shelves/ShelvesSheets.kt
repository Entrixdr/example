package app.aisle.ui.shelves

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton

@Composable
internal fun ShelvesSheets(state: ShelvesState, actions: ShelvesActions) {
    val close = { actions.open(null) }
    when (val sheet = state.sheet) {
        null -> Unit
        is ShelvesSheet.Type -> AisleSheet("Type a product", close) {
            NameField("Name", "", "Add", actions::type, key = sheet.added)
            if (sheet.added != null) {
                val where = state.aisle.aisle?.name?.takeIf { state.aisle.question == null }
                Text(
                    "${sheet.added} is added" + if (where == null) "." else " in $where.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                )
                SideButton("Done", close, Modifier.fillMaxWidth())
            }
        }
        is ShelvesSheet.NameBarcode -> AisleSheet("What is it called?", close) {
            Text("Barcode ${sheet.digits}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            NameField("Name", "", "Add", { actions.nameBarcode(sheet.digits, it) })
        }
        is ShelvesSheet.ChangeName -> AisleSheet("Put the name right", close) {
            NameField("Name", sheet.name, "Save", { actions.changeName(sheet, it) })
        }
    }
}

/** A field that is ready to type in, with its button. It starts again with [name] when [key] changes. */
@Composable
internal fun NameField(label: String, name: String, action: String, onDone: (String) -> Unit, key: Any? = null) {
    var text by rememberSaveable(key) { mutableStateOf(name) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    OutlinedTextField(
        text,
        { text = it },
        Modifier.fillMaxWidth().focusRequester(field),
        label = { Text(label) },
        maxLines = 3,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { if (text.isNotBlank()) onDone(text) },
    )
    MainButton(action, { onDone(text) }, Modifier.fillMaxWidth(), enabled = text.isNotBlank())
}
