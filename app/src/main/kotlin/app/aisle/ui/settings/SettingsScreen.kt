package app.aisle.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.BuildConfig
import app.aisle.core.formatCents
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.NotSaved
import app.aisle.ui.components.SideButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(container: AppContainer, nav: AisleNav) {
    val model = viewModel { SettingsViewModel(container.settings, container.shopping, container.storeMap, container.walk) }
    val state by model.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(model) {
        model.lookAtPermission()
        onPauseOrDispose {}
    }
    val actions = remember(model, nav) {
        SettingsActions(
            back = nav::back,
            setLimit = model::setLimit,
            setCurrencySymbol = model::setCurrencySymbol,
            setCard = model::setCard,
            openDiet = nav::toDiet,
            openMap = nav::toMap,
            stopTracking = model::stopTracking,
            deleteSteps = model::deleteSteps,
            notSavedSeen = model::notSavedSeen,
        )
    }
    SettingsContent(state, actions)
}

internal class SettingsActions(
    val back: () -> Unit = {},
    val setLimit: (Long?) -> Unit = {},
    val setCurrencySymbol: (String) -> Unit = {},
    val setCard: (shopId: Long, hasCard: Boolean) -> Unit = { _, _ -> },
    val openDiet: () -> Unit = {},
    val openMap: () -> Unit = {},
    val stopTracking: () -> Unit = {},
    val deleteSteps: () -> Unit = {},
    val notSavedSeen: () -> Unit = {},
)

private enum class SettingsDialog { LIMIT, DELETE_STEPS, DATA_LICENCE, FONT_LICENCE, SOFTWARE_LICENCES }

@Composable
internal fun SettingsContent(state: SettingsState?, actions: SettingsActions) {
    var dialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    Page("Settings", actions.back) {
        if (state == null) return@Page
        OpenRow("Spending limit", state.limitCents?.let { formatCents(it, state.currencySymbol) } ?: "No limit") {
            dialog = SettingsDialog.LIMIT
        }
        OpenRow("Allergens and diet", state.diet ?: "Not set up", actions.openDiet)

        if (state.shops.isNotEmpty()) {
            Section("Shop cards", "Where you have the card, card prices count in totals and best value.")
            for (shop in state.shops) {
                SwitchRow(shop.name, "I have this shop’s card", shop.hasCard, { actions.setCard(shop.id, it) })
            }
        }

        Section("Currency")
        Currencies(state.currencySymbol, actions.setCurrencySymbol)

        Section("Map")
        SwitchRow(
            "Step tracking",
            when {
                !state.canCountSteps -> "This phone cannot track steps and turns."
                state.isTrackingSteps -> "Counts your steps during a trip to draw the shop’s shape."
                else -> "Turn this on from the map, under Shape. The phone asks for permission there."
            },
            state.isTrackingSteps,
            { actions.stopTracking() },
            enabled = state.isTrackingSteps,
        )
        if (state.canCountSteps && !state.isTrackingSteps) OpenRow("Open the map", null, actions.openMap)
        OpenRow("Delete my step data", if (state.areStepsDeleted) "Deleted" else "The rest of the map stays.") {
            dialog = SettingsDialog.DELETE_STEPS
        }

        About { dialog = it }
    }
    val close = { dialog = null }
    when (dialog) {
        null -> Unit
        SettingsDialog.LIMIT -> AisleSheet("Spending limit", close) {
            Limit(state?.limitCents, state?.currencySymbol.orEmpty()) {
                actions.setLimit(it)
                close()
            }
        }
        SettingsDialog.DELETE_STEPS -> DeleteStepsDialog(state?.isTrackingSteps == true, actions.deleteSteps, close)
        SettingsDialog.DATA_LICENCE -> Licence("Product data", "OpenFoodFacts.txt", close)
        SettingsDialog.FONT_LICENCE -> Licence("Font licence", "BarlowCondensed-OFL.txt", close)
        SettingsDialog.SOFTWARE_LICENCES -> Licence("Software licences", "Software.txt", close)
    }
    if (state?.isNotSaved == true) NotSaved(actions.notSavedSeen)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Currencies(chosen: String, onChoose: (String) -> Unit) {
    FlowRow(Modifier.selectableGroup().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        for (symbol in (listOf("£", "€", "$") + chosen).distinct()) {
            Row(
                Modifier.selectable(symbol == chosen, role = Role.RadioButton) { onChoose(symbol) }.heightIn(min = 56.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(symbol == chosen, onClick = null)
                Text(symbol, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun About(open: (SettingsDialog) -> Unit) {
    Section("About Aisle")
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), Arrangement.spacedBy(12.dp)) {
        Paragraph("Your list, prices, trips, maps, steps and diet stay on this phone. Camera pictures are read here, and never saved or sent.")
        Paragraph(
            "Only the barcode of a product that is not built in is looked up online, at Open Food Facts, unless it was found there " +
                "in the last 30 days. If this phone has too little space to unpack the built-in list, built-in products are looked up too. " +
                "Nothing else is sent.",
        )
    }
    OpenRow("Product data", "Open Food Facts, Open Database Licence") { open(SettingsDialog.DATA_LICENCE) }
    OpenRow("Font licence", "Barlow Condensed, SIL Open Font Licence") { open(SettingsDialog.FONT_LICENCE) }
    OpenRow("Software licences", "AndroidX, Kotlin, OkHttp, ML Kit and others") { open(SettingsDialog.SOFTWARE_LICENCES) }
    Paragraph("Version ${BuildConfig.VERSION_NAME}", Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun ColumnScope.Limit(cents: Long?, symbol: String, onSet: (Long?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(cents?.let { formatCents(it, "") }.orEmpty()) }
    val typed = centsFrom(text)
    val isWrong = text.isNotBlank() && typed == null
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    Paragraph("The list tells you when the trolley goes over it.")
    OutlinedTextField(
        text,
        { text = it },
        Modifier.fillMaxWidth().focusRequester(field),
        label = { Text("Amount") },
        prefix = { Text(symbol, style = MaterialTheme.typography.bodyLarge) },
        singleLine = true,
        isError = isWrong,
        supportingText = {
            Text(
                if (isWrong) "Type an amount such as 50 or 49.50" else "For example 50 or 49.50",
                style = MaterialTheme.typography.bodySmall,
            )
        },
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { if (typed != null) onSet(typed) },
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (cents != null) SideButton("No limit", { onSet(null) })
        MainButton("Save", { onSet(typed) }, Modifier.weight(1f), enabled = typed != null)
    }
}

@Composable
private fun DeleteStepsDialog(isTracking: Boolean, onDelete: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onClose,
        title = { Text("Delete your step data?", style = MaterialTheme.typography.headlineSmall) },
        text = {
            Text(
                "The paths you walked are deleted for every shop" + (if (isTracking) ", and tracking stops for this trip. " else ". ") +
                    "Drawing a shop’s shape again takes about 5 more trips there. This cannot be undone.",
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        confirmButton = {
            DialogButton("Delete") {
                onDelete()
                onClose()
            }
        },
        dismissButton = { DialogButton("Keep it", onClose) },
    )
}

@Composable
private fun Licence(title: String, file: String, onClose: () -> Unit) {
    val assets = LocalContext.current.assets
    val text by produceState("") {
        value = withContext(Dispatchers.IO) { assets.open("licenses/$file").bufferedReader().use { it.readText() } }
    }
    AlertDialog(
        onClose,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
        confirmButton = { DialogButton("Close", onClose) },
    )
}
