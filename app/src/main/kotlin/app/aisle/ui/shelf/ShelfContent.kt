package app.aisle.ui.shelf

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aisle.ui.aisles.AisleActions
import app.aisle.ui.aisles.AisleButton
import app.aisle.ui.aisles.AisleChoice
import app.aisle.ui.aisles.AisleQuestion
import app.aisle.ui.aisles.AisleSheets
import app.aisle.ui.components.AisleIcons
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.NotSaved
import app.aisle.ui.components.money
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the user can do with the results. */
interface ShelfActions {
    fun hold()
    fun scanAgain()
    fun backToLive()
    fun choose(mark: String)
    fun dismissChoice()
    fun editName()
    fun editPrice()
    fun setName(name: String)
    fun setPrice(price: String)
    fun pickAnother()
    fun showWholeList()
    fun addToTrolley(itemId: Long?)
    fun addToList()
    fun undoAdding()
    fun forgetAdded(id: Int)
    fun notSavedSeen()
}

/** [setTorch] is null when there is nothing to switch on. */
data class CameraControls(val torchIsOn: Boolean, val setTorch: ((Boolean) -> Unit)?, val takePhoto: () -> Unit, val hasFailed: Boolean = false)

/** [livePicture] fills the space it is given. */
@Composable
fun ShelfContent(
    state: ShelfState,
    actions: ShelfActions,
    camera: CameraControls,
    onSetUpShop: () -> Unit,
    aisle: AisleChoice,
    aisleActions: AisleActions,
    livePicture: @Composable () -> Unit,
) = Box(Modifier.fillMaxSize()) {
    BackHandler(state.mode != ShelfMode.LIVE) { if (state.mode == ShelfMode.PHOTO) actions.backToLive() else actions.scanAgain() }
    val whereItIs = @Composable {
        if (aisle.hasShop) AisleButton(aisle, aisleActions::open, color = Color.Black.copy(alpha = 0.72f), contentColor = Color.White)
    }
    val panel = @Composable {
        Column {
            AisleQuestion(aisle, aisleActions, Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 4.dp))
            Panel(state, actions, camera)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            Row {
                Picture(state, actions, camera, Modifier.weight(1f), whereItIs, livePicture)
                Surface(Modifier.weight(1f).fillMaxHeight()) { Column(Modifier.statusBarsPadding()) { panel() } }
            }
        } else {
            PulledUp(rest = maxHeight * 0.5f, highest = maxHeight, picture = { Picture(state, actions, camera, Modifier, whereItIs, livePicture) }, panel)
        }
    }
    state.added?.let { AddedNote(it, actions, Modifier.align(Alignment.BottomCenter)) }
    state.choice?.let { ChoiceSheet(it, actions, onSetUpShop) }
    AisleSheets(aisle, aisleActions)
    if (state.isNotSaved) NotSaved(actions::notSavedSeen)
}

/** A panel over the lower part of the picture that can be pulled up over most of it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PulledUp(rest: Dp, highest: Dp, picture: @Composable () -> Unit, panel: @Composable () -> Unit) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val scaffold = rememberBottomSheetScaffoldState()
    val scope = rememberCoroutineScope()
    BackHandler(scaffold.bottomSheetState.currentValue == SheetValue.Expanded) { scope.launch { scaffold.bottomSheetState.partialExpand() } }
    BottomSheetScaffold(
        scaffoldState = scaffold,
        sheetContent = { Box(Modifier.fillMaxWidth().heightIn(min = rest, max = highest - top - 72.dp)) { panel() } },
        sheetPeekHeight = rest,
        sheetMaxWidth = Dp.Unspecified,
        sheetShape = MaterialTheme.shapes.large.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
        sheetContainerColor = MaterialTheme.colorScheme.background,
        sheetDragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 2.dp).size(36.dp, 4.dp).background(MaterialTheme.colorScheme.outline, CircleShape)) },
        containerColor = Color.Black,
    ) {
        // The panel overlaps by its rounded corners.
        Box(Modifier.fillMaxWidth().heightIn(max = highest - rest + 16.dp)) { picture() }
    }
}

// --- the picture ----------------------------------------------------------------------------------------------------

@Composable
private fun Picture(
    state: ShelfState, actions: ShelfActions, camera: CameraControls, modifier: Modifier, whereItIs: @Composable () -> Unit, livePicture: @Composable () -> Unit,
) = Box(modifier.fillMaxSize().background(Color.Black)) {
    ShelfPicture(state, actions, camera, livePicture)
    val help = state.help?.takeIf { state.mode == ShelfMode.LIVE && !camera.hasFailed && !state.results.isEmpty }
    Column(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp), Arrangement.spacedBy(8.dp)) {
        whereItIs()
        help?.let { OnPicture(it.inShort) }
    }
}

@Composable
private fun ShelfPicture(state: ShelfState, actions: ShelfActions, camera: CameraControls, livePicture: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize()) {
        val photo = state.photo
        if (state.mode == ShelfMode.PHOTO && photo != null) {
            ZoomablePhoto(photo.image, state.outlines, actions::choose)
            return@Box
        }
        livePicture()
        if (state.mode == ShelfMode.HELD) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) {
                Text("On hold", color = Color.White, style = MaterialTheme.typography.headlineMedium)
            }
            return@Box
        }
        LiveOutlines(state.outlines, actions::choose)
        if (camera.hasFailed) return@Box
        Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
            camera.setTorch?.let { TorchButton(camera.torchIsOn, it, Modifier.align(Alignment.CenterStart)) }
            Shutter(state.isTakingPhoto, camera.takePhoto, Modifier.align(Alignment.Center))
        }
    }

private val ShelfHelp.inShort get() = when (this) {
    ShelfHelp.MOVE_CLOSER -> "Move closer, about 30 cm from the labels"
    ShelfHelp.TRY_PHOTO -> "Can't read these labels. Try a photo"
    ShelfHelp.PHOTO_FAILED -> "The photo did not work. Try again"
}

@Composable
internal fun OnPicture(text: String, modifier: Modifier = Modifier) = Surface(
    modifier.semantics { liveRegion = LiveRegionMode.Polite },
    color = Color.Black.copy(alpha = 0.72f),
    contentColor = Color.White,
    shape = MaterialTheme.shapes.small,
) { Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge) }

@Composable
fun TorchButton(isOn: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = IconToggleButton(
    checked = isOn,
    onCheckedChange = onChange,
    modifier = modifier.size(56.dp).semantics {
        contentDescription = "Torch"
        stateDescription = if (isOn) "On" else "Off"
    },
    colors = IconButtonDefaults.iconToggleButtonColors(
        containerColor = Color.Black.copy(alpha = 0.6f), contentColor = Color.White,
        checkedContainerColor = Color.White, checkedContentColor = Color.Black,
    ),
) { Icon(AisleIcons.Torch, contentDescription = null) }

@Composable
fun Shutter(isBusy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) = Box(
    modifier.size(72.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f)).border(4.dp, Color.White, CircleShape)
        .clickable(enabled = !isBusy, role = Role.Button, onClickLabel = "take it", onClick = onClick)
        .semantics { contentDescription = "Take a photo" },
    contentAlignment = Alignment.Center,
) {
    if (isBusy) CircularProgressIndicator(Modifier.size(40.dp), color = Color.White)
    else Box(Modifier.size(54.dp).background(Color.White, CircleShape))
}

// --- the panel ------------------------------------------------------------------------------------------------------

@Composable
private fun Panel(state: ShelfState, actions: ShelfActions, camera: CameraControls) {
    if (state.results.isEmpty && state.mode != ShelfMode.PHOTO) return Advice(state, camera)
    Column {
        PanelHeader(state, actions)
        when {
            state.photo?.status == PhotoStatus.READING -> Box(Modifier.fillMaxWidth().padding(32.dp), Alignment.Center) { CircularProgressIndicator() }
            state.photo?.status == PhotoStatus.FAILED -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(16.dp)) {
                Text(
                    "Hold the phone closer, so that a few labels fill the picture. Behind a glass door, tilt it until the reflection is gone.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
                MainButton("Back to live view", actions::backToLive, Modifier.fillMaxWidth())
            }
            else -> ShelfResultList(state.results, actions::hold, actions::choose, padding = PaddingValues(bottom = if (state.added != null) 112.dp else 24.dp))
        }
    }
}

@Composable
private fun PanelHeader(state: ShelfState, actions: ShelfActions) = FlowRow(
    Modifier.fillMaxWidth().padding(start = 16.dp, top = if (state.photo?.status == PhotoStatus.FAILED) 12.dp else 0.dp, end = 8.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    itemVerticalAlignment = Alignment.CenterVertically,
) {
    val count = state.results.rows.size
    val prices = if (count == 1) "1 price" else "$count prices"
    val title = when {
        state.photo?.status == PhotoStatus.READING -> "Reading the photo"
        state.photo?.status == PhotoStatus.FAILED -> "No prices could be read"
        state.resultsAreOld -> "Last shelf"
        else -> prices
    }
    val best = state.results.rows.firstOrNull { it.note.isBest }?.name
    Text(
        title,
        Modifier.semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
            if (title == prices && !best.isNullOrBlank()) contentDescription = "$prices. Best value: $best"
        },
        style = MaterialTheme.typography.titleLarge,
    )
    val (label, action) = when (state.mode) {
        ShelfMode.LIVE -> "Hold the list" to actions::hold
        ShelfMode.HELD -> "Scan again" to actions::scanAgain
        ShelfMode.PHOTO -> "Back to live view" to actions::backToLive
    }
    if (state.photo?.status != PhotoStatus.FAILED) {
        TextButton(action, Modifier.heightIn(min = 56.dp)) { Text(label, style = MaterialTheme.typography.labelLarge) }
    }
}

@Composable
private fun Advice(state: ShelfState, camera: CameraControls) = Column(
    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    val (title, text) = if (camera.hasFailed) {
        "The camera did not open" to "Close other apps that use it. Then leave this page and open it again."
    } else when (state.help) {
        ShelfHelp.TRY_PHOTO -> "These labels are hard to read" to "Glass doors reflect the lights. Open the door or tilt the phone, or take a photo instead."
        ShelfHelp.PHOTO_FAILED -> "The photo did not work" to "Hold the phone still and try again."
        else -> "Point at the shelf labels" to "Move closer, about 30 cm from the labels. Prices show here once they are read, best value first."
    }
    Column(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
    }
    if (!camera.hasFailed && (state.help == ShelfHelp.TRY_PHOTO || state.help == ShelfHelp.PHOTO_FAILED)) {
        MainButton("Take a photo instead", camera.takePhoto, Modifier.fillMaxWidth(), enabled = !state.isTakingPhoto)
    }
}

// --- after adding ---------------------------------------------------------------------------------------------------

@Composable
private fun AddedNote(added: Added, actions: ShelfActions, modifier: Modifier) {
    val time = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(NOTE_MILLIS, containsText = true, containsControls = true) ?: NOTE_MILLIS
    LaunchedEffect(added.id) {
        delay(time)
        actions.forgetAdded(added.id)
    }
    val what = when (added.where) {
        AddedWhere.TROLLEY -> "${added.name} is in the trolley"
        AddedWhere.LIST -> "${added.name} is on your list"
        AddedWhere.PRICE_ON_LIST -> "Price saved for ${added.name}"
        AddedWhere.OFFER_ON_LIST -> "Offer saved for ${added.name}"
        AddedWhere.TAKEN_BACK -> "${added.name}: undone"
    }
    val total = "Trolley ${money(added.trolleyCents)}" + if (added.withoutPrice > 0) ", ${added.withoutPrice} without a price" else ""
    Surface(
        modifier.fillMaxWidth().padding(8.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = MaterialTheme.shapes.medium,
    ) {
        FlowRow(Modifier.padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 8.dp), Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(what, style = MaterialTheme.typography.bodyLarge)
                Text(total, style = MaterialTheme.typography.titleLarge)
            }
            if (added.where != AddedWhere.TAKEN_BACK) {
                TextButton(actions::undoAdding, Modifier.heightIn(min = 56.dp)) {
                    Text("Undo", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private const val NOTE_MILLIS = 8_000L
