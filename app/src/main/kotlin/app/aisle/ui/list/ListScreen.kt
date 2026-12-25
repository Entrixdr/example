package app.aisle.ui.list

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.core.formatCents
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.components.LocalCurrency
import app.aisle.ui.components.MainButton

@Composable
fun ListScreen(container: AppContainer, nav: AisleNav) {
    val model = viewModel { ListViewModel(container.shopping, container.storeMap, container.settings, createSavedStateHandle()) }
    val state by model.state.collectAsStateWithLifecycle()
    val actions = remember(model, nav) {
        ListActions(
            addFirstShop = model::addFirstShop,
            draft = model::type,
            add = model::add,
            addSuggestion = model::addSuggestion,
            addedShown = model::addedShown,
            tick = model::tick,
            putBack = model::putBack,
            openPad = model::openPad,
            changePad = model::changePad,
            savePad = model::savePad,
            closePad = model::closePad,
            toggleTrolley = model::toggleTrolley,
            open = model::open,
            saveItem = model::saveItem,
            deleteItem = model::deleteItem,
            undoDelete = model::undoDelete,
            noticeSeen = model::noticeSeen,
            addShop = model::addShop,
            renameShop = model::renameShop,
            deleteShop = model::deleteShop,
            switchShop = model::switchShop,
            moveOn = model::moveOn,
            correctShop = model::correctShop,
            finishTrip = model::finishTrip,
            checkReceipt = {
                model.checkReceipt()
                nav.toReceipt()
            },
            openSettings = nav::toSettings,
        )
    }
    ListContent(state, model.draft, actions)
}

@Composable
internal fun ListContent(state: ListState, draft: String, actions: ListActions, modifier: Modifier = Modifier) {
    when (state) {
        ListState.Loading -> Box(modifier.fillMaxSize())
        ListState.NoShop -> FirstShop(actions.addFirstShop, modifier)
        is ListState.Ready -> ShoppingList(state, draft, actions, modifier)
    }
}

@Composable
private fun FirstShop(onStart: (String) -> Unit, modifier: Modifier) {
    var name by rememberSaveable { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    Column(
        modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.Bottom),
    ) {
        Text(
            "Which shop are you going to?",
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        OutlinedTextField(
            name,
            { name = it },
            Modifier.fillMaxWidth().focusRequester(field),
            label = { Text("Name of the shop") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions { if (name.isNotBlank()) onStart(name) },
        )
        MainButton("Start my list", { onStart(name) }, Modifier.fillMaxWidth(), enabled = name.isNotBlank())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShoppingList(ready: ListState.Ready, draft: String, actions: ListActions, modifier: Modifier) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    val focus = LocalFocusManager.current
    BackHandler(enabled = ready.pad != null, actions.closePad)
    // The pad takes the place of the keyboard.
    LaunchedEffect(ready.pad?.item?.id) { if (ready.pad != null) focus.clearFocus() }
    BoxWithConstraints(modifier.fillMaxSize().imePadding()) {
        val left = maxHeight - (if (ready.pad == null) AddBarHeight else PadHeight)
        // Names need the full width once the letters are large or the phone is narrow.
        val isNarrow = maxWidth / LocalDensity.current.fontScale < 300.dp
        Column(Modifier.nestedScroll(scroll.nestedScrollConnection)) {
            ListHeader(ready, scroll, isCompact = left < 340.dp, isNarrow, actions)
            Box(Modifier.weight(1f)) {
                ListRows(ready, isNarrow, actions)
                Notices(ready.notice, actions, Modifier.align(Alignment.BottomCenter))
            }
            if (ready.pad != null) PricePadPanel(ready.pad, this@BoxWithConstraints.maxHeight, actions) else AddBar(ready, draft, actions)
        }
    }
    ListSheets(ready, actions)
}

@Composable
private fun Notices(notice: Notice?, actions: ListActions, modifier: Modifier) {
    val host = remember { SnackbarHostState() }
    val latest by rememberUpdatedState(actions)
    val symbol = LocalCurrency.current
    LaunchedEffect(notice) {
        val answer = when (notice) {
            null -> return@LaunchedEffect
            is Notice.Deleted -> host.showSnackbar("${notice.item.name} deleted", "Undo", duration = SnackbarDuration.Long)
            Notice.NotSaved -> host.showSnackbar("That was not saved. Your phone may be full.", duration = SnackbarDuration.Long)
            is Notice.Finished -> host.showSnackbar(finishedText(notice, symbol), duration = SnackbarDuration.Long)
        }
        if (answer == SnackbarResult.ActionPerformed) latest.undoDelete() else latest.noticeSeen()
    }
    SnackbarHost(host, modifier)
}

private fun finishedText(notice: Notice.Finished, symbol: String) =
    if (notice.items == 0) "Trip finished" else "Trip finished: ${things(notice.items)}, ${formatCents(notice.cents, symbol)}"

internal fun things(count: Int) = if (count == 1) "1 thing" else "$count things"
