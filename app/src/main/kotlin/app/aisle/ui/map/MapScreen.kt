package app.aisle.ui.map

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.core.map.Certainty
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.NotSaved

/** [isAsked] when someone is to be found something straight away, whatever is open here. */
@Composable
fun MapScreen(container: AppContainer, nav: AisleNav, isAsked: Boolean = false, onAsked: () -> Unit = {}) {
    val model = viewModel {
        MapViewModel(container.shopping, container.storeMap, container.settings, container.walk, createSavedStateHandle())
    }
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    // Android only says that it will not ask again. That is also so before the first answer, and closing the question is none.
    var wasAsked by rememberSaveable { mutableStateOf(false) }
    val question = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        model.answered(canAskAgain = !wasAsked || isWorthAsking(activity))
        wasAsked = true
    }
    LifecycleResumeEffect(model) {
        model.lookAtPermission()
        onPauseOrDispose {}
    }
    val actions = remember(model, nav, context) {
        MapActions(
            show = model::show,
            open = model::open,
            tick = model::tick,
            putBack = model::putBack,
            add = model::add,
            stopTracking = model::stopTracking,
            turnOnTracking = {
                if (isWorthAsking(activity)) wasAsked = true
                if (questions.isEmpty()) model.answered(canAskAgain = false) else question.launch(questions)
            },
            openPhoneSettings = { openAppSettings(context) },
            scanShelf = nav::toShelf,
            openList = nav::toList,
            notSavedSeen = model::notSavedSeen,
        )
    }
    val find = rememberFind(container, nav, model.state, isAsked) {
        model.open(null)
        onAsked()
    }
    MapContent(state, actions, find = find)
}

/** The first is needed to count steps. The second only shows the notification: without it the map still has a Stop button. */
private val questions: Array<String> = listOfNotNull(
    Manifest.permission.ACTIVITY_RECOGNITION.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q },
    Manifest.permission.POST_NOTIFICATIONS.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU },
).toTypedArray()

private fun isWorthAsking(activity: android.app.Activity?) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && activity != null &&
    ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.ACTIVITY_RECOGNITION)

private fun openAppSettings(context: Context) = try {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
} catch (_: ActivityNotFoundException) {
}

@Composable
internal fun MapContent(state: MapState, actions: MapActions, modifier: Modifier = Modifier, find: Find = Find()) {
    // Keeps the place on the map while the answers are over it.
    val kept = rememberSaveableStateHolder()
    val ready = state as? MapState.Ready
    when {
        state == MapState.NoShop -> return NothingYet(
            "Which shop is it?", "Every shop gets its own map. First name your shop on the list.",
            "Go to the list", actions.openList, modifier.statusBarsPadding(),
        )
        find.state.isOpen -> Column(modifier.fillMaxSize().statusBarsPadding()) {
            FindField(find, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            FindPage(find, Modifier.weight(1f))
        }
        ready != null -> kept.SaveableStateProvider("map") { StoreMapPage(ready, actions, find, modifier) }
        // A big shop takes a while to draw, and nobody has to wait for that to ask.
        else -> Box(modifier.fillMaxSize().statusBarsPadding()) {
            if (find.state.hasShop) FindField(find, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
    FindSheets(find, ready, actions)
}

@Composable
private fun StoreMapPage(ready: MapState.Ready, actions: MapActions, find: Find, modifier: Modifier) = BoxWithConstraints(modifier.fillMaxSize().statusBarsPadding()) {
    // What the strip at the bottom points at. A tap on it a second time has to work too, so it is a new object each time.
    var target by remember { mutableStateOf<Target?>(null) }
    val go = { id: String -> target = Target(id) }
    val lit = find.state.lit?.let { Lit(it, isUnderSheet = find.state.chosen?.isOpen == true) }
    ShowLit(ready, find.state.lit, actions)
    val isEmpty = ready.stops.isEmpty() && !ready.hasFailed && ready.view == MapView.ROUTE
    // Where a list and large letters leave little room for the map, the buttons go below it.
    val leastHeight = (if (ready.listSize > 0) 420.dp else 320.dp) * LocalDensity.current.fontScale
    val isCramped = maxHeight < leastHeight
    val tools = @Composable { ShelfTools(find.actions) }
    Column(Modifier.fillMaxSize()) {
        Header(ready, find) {
            // Taken away while its stop is still lit up, the light would stay on.
            if (it != ready.view) target = null
            actions.show(it)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                ready.view == MapView.SHAPE -> ShapeView(ready, target, lit, actions)
                ready.hasFailed -> NothingYet(
                    "The map could not be drawn", "Your list and the search still work. Aisle tries again after your next scan or tick.",
                    "Scan a shelf", actions.scanShelf,
                )
                ready.stops.isEmpty() -> NothingYet(
                    "No map yet",
                    "Walk along the shelves with the camera, and every product it reads goes on the map with its aisle. Scans and ticks fill it in too.",
                    "Scan a shelf", actions.scanShelf, addShelves = find.actions.addShelves,
                )
                else -> RouteView(ready, target, lit, actions, below = { if (isCramped) tools() })
            }
        }
        if (!isCramped && !isEmpty) tools()
        if (ready.stops.isNotEmpty()) {
            Strip(ready, actions) { id ->
                val isOnShape = ready.view == MapView.SHAPE && ready.shape.spotOf(id) != null
                if (!isOnShape) actions.show(MapView.ROUTE)
                go(id)
            }
        }
    }
    MapSheets(
        ready, actions,
        onProduct = {
            actions.open(null)
            find.actions.choose(it.itemKeys)
        },
    ) { id ->
        actions.open(null)
        actions.show(MapView.ROUTE)
        go(id)
    }
    if (ready.isNotSaved) NotSaved(actions.notSavedSeen)
}

/** A stop to bring into view. */
internal class Target(val id: String)

/** On a phone on its side there is room for all of it in one line. */
@Composable
private fun Header(ready: MapState.Ready, find: Find, onShow: (MapView) -> Unit) = BoxWithConstraints {
    if (maxWidth >= 560.dp * LocalDensity.current.fontScale) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            FindField(find, Modifier.weight(1f).padding(start = 16.dp, top = 4.dp, bottom = 4.dp))
            NameAndSwitch(ready, onShow, Modifier.weight(1f))
        }
    } else {
        Column {
            FindField(find, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
            NameAndSwitch(ready, onShow, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NameAndSwitch(ready: MapState.Ready, onShow: (MapView) -> Unit, modifier: Modifier) {
    FlowRow(
        modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            ready.shop.name,
            Modifier.weight(1f).widthIn(min = 96.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ViewSwitch(ready.view, onShow)
    }
}

@Composable
private fun ViewSwitch(view: MapView, onShow: (MapView) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.selectableGroup().padding(vertical = 4.dp)
            .drawBehind { drawRoundRect(scheme.surfaceContainerHighest, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)) },
    ) {
        for ((choice, name) in listOf(MapView.ROUTE to "Route", MapView.SHAPE to "Shape")) {
            val isChosen = view == choice
            Box(
                Modifier.clip(MaterialTheme.shapes.extraLarge)
                    .background(if (isChosen) scheme.primary else scheme.primary.copy(alpha = 0f))
                    .selectable(isChosen, role = Role.Tab) { onShow(choice) }
                    .heightIn(min = 48.dp).widthIn(min = 72.dp).padding(horizontal = 16.dp),
                Alignment.Center,
            ) {
                Text(name, style = MaterialTheme.typography.labelLarge, color = if (isChosen) scheme.onPrimary else scheme.onSurface)
            }
        }
    }
}

/** Before there is anything to show. The line is what the map is going to look like. */
@Composable
private fun NothingYet(title: String, text: String, button: String, onClick: () -> Unit, modifier: Modifier = Modifier, addShelves: (() -> Unit)? = null) {
    Column(modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            GhostLine(Modifier.fillMaxWidth().height(190.dp))
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (addShelves == null) MainButton(button, onClick, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp))
        else MainAndSide("Add shelves", addShelves, button, onClick, Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
    }
}

@Composable
private fun GhostLine(modifier: Modifier) {
    val colours = routeColours()
    val scheme = MaterialTheme.colorScheme
    Spacer(
        modifier.drawBehind {
            val width = 12.dp.toPx()
            val left = 24.dp.toPx()
            val right = size.width - 24.dp.toPx()
            val rows = List(3) { 24.dp.toPx() + it * (size.height - 48.dp.toPx()) / 2 }
            val bend = 24.dp.toPx()
            val line = androidx.compose.ui.graphics.Path().apply {
                moveTo(left, rows[0])
                lineTo(right - bend, rows[0])
                quadraticTo(right, rows[0], right, rows[0] + bend)
                lineTo(right, rows[1] - bend)
                quadraticTo(right, rows[1], right - bend, rows[1])
                lineTo(left + bend, rows[1])
                quadraticTo(left, rows[1], left, rows[1] + bend)
                lineTo(left, rows[2] - bend)
                quadraticTo(left, rows[2], left + bend, rows[2])
                lineTo(size.width * 0.55f, rows[2])
            }
            drawPath(line, colours.of(Certainty.SKETCH), style = Stroke(width, cap = StrokeCap.Round))
            val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.6.dp.toPx()))
            fun stop(share: Float, row: Int) {
                val at = Offset(left + (right - left) * share, rows[row])
                drawCircle(scheme.surface, 13.dp.toPx(), at)
                drawCircle(scheme.outline, 10.dp.toPx(), at, style = Stroke(2.dp.toPx(), pathEffect = dash))
            }
            stop(0.05f, 0); stop(0.42f, 0); stop(0.78f, 0); stop(0.68f, 1); stop(0.28f, 1); stop(0.36f, 2)
        },
    )
}
