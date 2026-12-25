package app.aisle.ui.map

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

private const val FIND = "Find a product"
private val FieldHeight = 56.dp

@Composable
internal fun FindField(find: Find, modifier: Modifier = Modifier) = if (find.state.isOpen) OpenField(find, modifier) else ClosedField(find, modifier)

/** Only looks like a field. A tap opens the real one with everything in it selected, so that the next letter starts a new question. */
@Composable
private fun ClosedField(find: Find, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier.clip(shape).border(1.dp, scheme.outline, shape).heightIn(min = FieldHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "type a name", onClick = find.actions.open)
                .clearAndSetSemantics { contentDescription = if (find.query.isEmpty()) FIND else "$FIND. Asked last: ${find.query}" }
                .heightIn(min = FieldHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(16.dp))
            Icon(Icons.Default.Search, contentDescription = null, tint = scheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(
                find.query.ifEmpty { FIND },
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = if (find.query.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (find.query.isNotEmpty() || find.state.lit != null) Clear(find.actions.clear)
    }
}

@Composable
private fun OpenField(find: Find, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val window = LocalWindowInfo.current
    var typed by remember { mutableStateOf(TextFieldValue(find.query, TextRange(find.query.length))) }
    val shown = if (typed.text == find.query) typed else TextFieldValue(find.query, TextRange(find.query.length))
    LaunchedEffect(find.isKeyboardWanted) {
        if (!find.isKeyboardWanted) return@LaunchedEffect
        typed = TextFieldValue(find.query, TextRange(0, find.query.length))
        focus.requestFocus()
        // An app that has only just come to the front gets no keyboard yet.
        snapshotFlow { window.isWindowFocused }.first { it }
        keyboard?.show()
        find.keyboardShown()
    }
    OutlinedTextField(
        shown,
        {
            typed = it
            if (it.text != find.query) find.actions.type(it.text)
        },
        modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = FIND },
        placeholder = { Text(FIND, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { IconButton(find::back, Modifier.size(48.dp)) { Icon(Icons.AutoMirrored.Default.ArrowBack, contentDescription = "Back") } },
        trailingIcon = if (find.query.isEmpty()) null else ({
            Clear {
                find.actions.clear()
                focus.requestFocus()
                keyboard?.show()
            }
        }),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { keyboard?.hide() },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    )
}

@Composable
private fun Clear(onClick: () -> Unit) = IconButton(onClick, Modifier.size(48.dp)) { Icon(Icons.Default.Close, contentDescription = "Clear the search") }
