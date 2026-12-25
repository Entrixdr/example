package app.aisle.ui.check

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav

@Composable
fun CheckScreen(container: AppContainer, nav: AisleNav, barcode: String? = null) =
    CheckScreen(container, nav, barcode, rememberPhoneCamera())

@Composable
internal fun CheckScreen(container: AppContainer, nav: AisleNav, barcode: String?, camera: CheckCamera) {
    val model = viewModel {
        CheckViewModel(
            barcode, container.products, container.compare, container.shopping, container.storeMap, container.settings,
            createSavedStateHandle(),
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.hasBack, model::back)
    val hasBack by rememberUpdatedState(state.hasBack)
    // Kept here, so that coming back from a product finds the comparison where it was.
    val compared = rememberLazyListState()
    val actions = remember(model, nav) {
        CheckActions(
            see = model::see,
            openTyping = model::openTyping,
            closeTyping = model::closeTyping,
            type = model::type,
            lookUpTyped = model::lookUpTyped,
            tryAgain = model::tryAgain,
            scanAnother = model::scanAnother,
            photographLabel = model::photographLabel,
            readLabel = model::readLabel,
            addToTrolley = model::addToTrolley,
            addToList = model::addToList,
            openNaming = model::openNaming,
            closeNaming = model::closeNaming,
            rename = model::rename,
            openSwap = model::openSwap,
            openCompare = {
                compared.requestScrollToItem(0)
                model.openCompare()
            },
            sortBy = {
                compared.requestScrollToItem(0)
                model.sortBy(it)
            },
            openProduct = model::openProduct,
            remove = model::remove,
            clear = model::clear,
            undo = model::undo,
            noticeSeen = model::noticeSeen,
            back = { if (hasBack) model.back() else nav.back() },
            openDiet = nav::toDiet,
            openList = nav::toList,
        )
    }
    CheckContent(state, TypedBarcode(model.typed, model.typedProblem), camera, actions, compared = compared)
}

internal data class TypedBarcode(val digits: String = "", val problem: String? = null)

@Composable
internal fun CheckContent(
    state: CheckState,
    typed: TypedBarcode,
    camera: CheckCamera,
    actions: CheckActions,
    modifier: Modifier = Modifier,
    compared: LazyListState = rememberLazyListState(),
) {
    val notices = remember { SnackbarHostState() }
    Notices(state.notice, notices, actions)
    Box(modifier.fillMaxSize()) {
        when (val view = state.view) {
            CheckView.Loading -> Unit
            is CheckView.Scan -> ScanView(view, typed, camera, notices, actions)
            is CheckView.LookingUp -> LookingUpView(view, notices, actions)
            is CheckView.NoResult -> NoResultView(view, notices, actions)
            // A new result starts at the top, where the answer is.
            is CheckView.Result -> key(view.id) { ResultView(view, notices, actions) }
            is CheckView.Label -> LabelView(view, camera, notices, actions)
            is CheckView.Compare -> CompareView(view, compared, notices, actions)
        }
    }
}

@Composable
private fun Notices(notice: CheckNotice?, host: SnackbarHostState, actions: CheckActions) {
    val latest by rememberUpdatedState(actions)
    LaunchedEffect(notice) {
        val (text, action) = when (notice) {
            null -> return@LaunchedEffect
            is CheckNotice.Added -> notice.text to "Undo"
            is CheckNotice.Removed -> (notice.products.singleOrNull()?.let { "${it.facts.title} removed" } ?: "${notice.products.size} products removed") to "Undo"
            CheckNotice.NoShop -> "Add a shop first, on the list" to "Open list"
            CheckNotice.NotSaved -> "That was not saved. Your phone may be full." to null
        }
        val answer = host.showSnackbar(text, action, duration = SnackbarDuration.Long)
        when {
            answer != SnackbarResult.ActionPerformed -> latest.noticeSeen()
            notice == CheckNotice.NoShop -> {
                latest.noticeSeen()
                latest.openList()
            }
            else -> latest.undo()
        }
    }
}
