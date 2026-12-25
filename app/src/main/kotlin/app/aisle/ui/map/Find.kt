package app.aisle.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.core.map.StoreMap
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The search as the Map tab has it. */
internal class Find(
    val state: FindState = FindState(),
    val query: String = "",
    val isKeyboardWanted: Boolean = false,
    val keyboardShown: () -> Unit = {},
    val actions: FindActions = FindActions(),
) {
    /** One step back: from an aisle to all of them, and from there to the map. */
    fun back() = if (state.aisle != null) actions.openAisle(null) else actions.close()
}

/** The section of what was looked for. [isUnderSheet] while its sheet takes up the lower part of the screen. */
@Immutable
internal data class Lit(val sectionId: String, val isUnderSheet: Boolean)

/** With [isAsked] a new question starts at once, and [onAsked] is told. */
@Composable
internal fun rememberFind(container: AppContainer, nav: AisleNav, map: Flow<MapState>, isAsked: Boolean, onAsked: () -> Unit): Find {
    val model = viewModel {
        val drawn = map.map { (it as? MapState.Ready)?.map ?: StoreMap(emptyList(), null, 0) }
        FindViewModel(container.shopping, container.storeMap, container.aisles, drawn, createSavedStateHandle())
    }
    val state by model.state.collectAsStateWithLifecycle()
    val actions = remember(model, nav) {
        FindActions(
            model::open, model::close, model::type, model::clear, model::openAisle, model::choose, model::closeChosen, model::takeOut, model::putBack,
            model::rename, model::startAdding, model::addTo, model::addToNew, nav::toAddShelves, nav::toAisles, model::notSavedSeen,
        )
    }
    LaunchedEffect(isAsked) {
        if (isAsked) {
            model.openAnew()
            onAsked()
        }
    }
    return Find(state, model.query, model.isKeyboardWanted, model::keyboardShown, actions)
}

/** In the shape a section that is not drawn there cannot light up, so the route has to show it. */
@Composable
internal fun ShowLit(ready: MapState.Ready, lit: String?, actions: MapActions) {
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    val isWorkedOut = ready.view == MapView.ROUTE || ready.shape.plan != null
    LaunchedEffect(lit, isWorkedOut) {
        // Only once, or nobody could look at the shape while something is lit up.
        if (lit == shown || !isWorkedOut) return@LaunchedEffect
        if (lit != null && ready.view == MapView.SHAPE && ready.shape.spotOf(lit) == null) actions.show(MapView.ROUTE)
        shown = lit
    }
}

/** What fills the map in, without a list and without a trip. */
@Composable
internal fun ShelfTools(actions: FindActions) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalButton(actions.addShelves, Modifier.weight(1f).heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Add shelves", style = MaterialTheme.typography.labelLarge)
        }
        TextButton(actions.arrangeAisles, Modifier.heightIn(min = 48.dp)) { Text("Aisles", style = MaterialTheme.typography.labelLarge) }
    }
}

/** Side by side where there is little height. */
@Composable
internal fun MainAndSide(main: String, onMain: () -> Unit, side: String, onSide: () -> Unit, modifier: Modifier = Modifier) = BoxWithConstraints(modifier) {
    val gap = Arrangement.spacedBy(8.dp)
    if (maxWidth >= 480.dp * LocalDensity.current.fontScale) {
        Row(horizontalArrangement = gap) {
            MainButton(main, onMain, Modifier.weight(1f))
            SideButton(side, onSide, Modifier.weight(1f))
        }
    } else {
        Column(verticalArrangement = gap) {
            MainButton(main, onMain, Modifier.fillMaxWidth())
            SideButton(side, onSide, Modifier.fillMaxWidth())
        }
    }
}
