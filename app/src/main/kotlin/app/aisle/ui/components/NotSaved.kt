package app.aisle.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** For a change that could not be stored. */
@Composable
internal fun NotSaved(onSeen: () -> Unit) {
    AlertDialog(
        onDismissRequest = onSeen,
        title = { Text("That was not saved", style = MaterialTheme.typography.headlineSmall) },
        text = { Text("Your phone may be full. Make some space, and then try again.", style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { TextButton(onSeen, Modifier.heightIn(min = 48.dp)) { Text("OK", style = MaterialTheme.typography.labelLarge) } },
    )
}
