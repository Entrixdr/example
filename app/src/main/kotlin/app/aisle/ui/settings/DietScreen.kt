package app.aisle.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.components.SideButton

@Composable
fun DietScreen(container: AppContainer, nav: AisleNav) {
    val model = viewModel { DietViewModel(container.settings) }
    val state by model.state.collectAsStateWithLifecycle()
    DietContent(state, nav::back, model::set, model::set, model::addWords, model::removeWord, model::noticeSeen, model::notSavedSeen)
}

@Composable
internal fun DietContent(
    state: DietState?,
    onBack: () -> Unit,
    onAllergen: (Allergen, Boolean) -> Unit,
    onDiet: (Diet, Boolean) -> Unit,
    onAddWords: (String) -> Unit,
    onRemoveWord: (String) -> Unit,
    onNoticeSeen: () -> Unit,
    onNotSavedSeen: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    fun add() {
        onAddWords(typed)
        typed = ""
    }

    // Everything else here is saved at once, so a word that is left in the field would seem to be too.
    val isWord = wordsFrom(typed).isNotEmpty()
    fun leave() {
        if (isWord) add()
        val willSeeNotice = isWord && state?.isNoticeToCome == true
        if (!willSeeNotice) onBack()
    }
    BackHandler(isWord, ::leave)
    // From another app the user may never come back to this page. Turning the phone stops it too, but only for a moment.
    val activity = LocalActivity.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (isWord && activity?.isChangingConfigurations != true) add() }
    Page("Allergens and diet", ::leave) {
        if (state == null) return@Page
        Paragraph(
            "Choose what to look out for. Aisle can miss things, so always read the label on the packet.",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Section("Allergens")
        for (allergen in allergensByName) {
            SwitchRow(
                allergen.ukName, allergen.examples, allergen in state.allergens, { onAllergen(allergen, it) },
                on = "looking out for it", off = "not looking out for it",
            )
        }
        Section("Diet")
        SwitchRow("Vegan", null, Diet.VEGAN in state.diets, { onDiet(Diet.VEGAN, it) })
        SwitchRow("Vegetarian", null, Diet.VEGETARIAN in state.diets, { onDiet(Diet.VEGETARIAN, it) })
        Section("Words to avoid", "Aisle looks for these in the ingredients, spelled as you type them. For example: palm oil")
        for (word in state.avoidWords) WordRow(word) { onRemoveWord(word) }
        NewWord(typed, { typed = it }, isWord, ::add)
    }
    if (state?.isNotSaved == true) NotSaved(onNotSavedSeen) else if (state?.mustSeeNotice == true) Notice(onNoticeSeen)
}

@Composable
private fun NotSaved(onSeen: () -> Unit) {
    AlertDialog(
        onDismissRequest = onSeen,
        title = { Text("That was not saved", style = MaterialTheme.typography.headlineSmall) },
        text = { Text("Your phone may be full. Make some space, and then try again.", style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { DialogButton("OK", onSeen) },
    )
}

@Composable
private fun WordRow(word: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(word, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        IconButton(onRemove, Modifier.size(56.dp)) { Icon(Icons.Default.Close, contentDescription = "Remove $word") }
    }
}

@Composable
private fun NewWord(text: String, onType: (String) -> Unit, isWord: Boolean, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        OutlinedTextField(
            text,
            onType,
            Modifier.weight(1f),
            label = { Text("Word to avoid") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions { if (isWord) onAdd() },
        )
        if (isWord) SideButton("Add", onAdd)
    }
}

/** Has to be answered: neither Back nor a tap beside it closes it. */
@Composable
private fun Notice(onSeen: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text("The packet is what counts", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Text(
                "Aisle can miss things, and the product data it uses has gaps. If it finds nothing, that does not mean " +
                    "nothing is there. Always read the label on the packet.",
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = { DialogButton("I understand", onSeen) },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
    )
}
