package app.aisle.ui.shelves

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aisle.ui.aisles.AisleActions
import app.aisle.ui.aisles.AisleButton
import app.aisle.ui.aisles.AisleSheets
import app.aisle.ui.aisles.Aisles
import app.aisle.ui.aisles.WHICH_AISLE
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.NotSaved
import app.aisle.ui.components.SideButton
import app.aisle.ui.shelf.CameraControls
import app.aisle.ui.shelf.OnPicture
import app.aisle.ui.shelf.Shutter
import app.aisle.ui.shelf.TorchButton

/** [camera] is null for someone who only types. [livePicture] fills the space it is given. */
@Composable
internal fun ShelvesContent(
    state: ShelvesState, actions: ShelvesActions, aisleActions: AisleActions, camera: CameraControls?, onBack: () -> Unit, livePicture: @Composable () -> Unit,
) {
    when (state.page) {
        ShelvesPage.LOADING -> Box(Modifier.fillMaxSize())
        ShelvesPage.WHICH_SHOP -> QuestionPage("Which shop is it?", onBack) {
            Text("Every shop gets its own map.", style = MaterialTheme.typography.bodyLarge)
            NameField("Name of the shop", "", "Go on", actions::nameShop)
        }
        ShelvesPage.WHICH_AISLE -> QuestionPage(WHICH_AISLE, onBack) { Aisles(state.aisle, aisleActions) }
        ShelvesPage.SHELVES -> {
            Shelves(state, actions, aisleActions, camera, onBack, livePicture)
            AisleSheets(state.aisle, aisleActions)
            ShelvesSheets(state, actions)
        }
    }
    if (state.isNotSaved) NotSaved(actions::notSavedSeen)
}

@Composable
private fun QuestionPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Back(onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom),
        ) {
            Text(
                title, Modifier.semantics { heading() },
                style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun Back(onBack: () -> Unit, isOnPicture: Boolean = false) = IconButton(
    onBack, Modifier.size(56.dp),
    colors = if (isOnPicture) IconButtonDefaults.iconButtonColors(Color.Black.copy(alpha = 0.6f), Color.White) else IconButtonDefaults.iconButtonColors(),
) { Icon(Icons.AutoMirrored.Default.ArrowBack, contentDescription = "Back") }

@Composable
private fun Shelves(
    state: ShelvesState, actions: ShelvesActions, aisleActions: AisleActions, camera: CameraControls?, onBack: () -> Unit, livePicture: @Composable () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    when {
        camera == null -> Column(Modifier.statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Back(onBack)
                TextButton({ actions.typeOnly(false) }, Modifier.heightIn(min = 48.dp)) {
                    Text("Use the camera", style = MaterialTheme.typography.labelLarge)
                }
            }
            Panel(state, actions, aisleActions, null)
        }
        maxWidth > maxHeight -> Row {
            Picture(state, camera, onBack, Modifier.weight(1f).fillMaxHeight(), livePicture)
            Surface(Modifier.weight(1f).fillMaxHeight()) { Column(Modifier.statusBarsPadding()) { Panel(state, actions, aisleActions, camera) } }
        }
        else -> Column {
            Picture(state, camera, onBack, Modifier.fillMaxWidth().height(this@BoxWithConstraints.maxHeight * 0.4f), livePicture)
            Surface(Modifier.weight(1f)) { Panel(state, actions, aisleActions, camera) }
        }
    }
}

// --- the picture ----------------------------------------------------------------------------------------------------

@Composable
private fun Picture(state: ShelvesState, camera: CameraControls, onBack: () -> Unit, modifier: Modifier, livePicture: @Composable () -> Unit) =
    Box(modifier.clipToBounds().background(Color.Black)) {
        livePicture()
        Row(Modifier.statusBarsPadding().padding(8.dp), Arrangement.spacedBy(8.dp)) {
            Back(onBack, isOnPicture = true)
            if (!camera.hasFailed && !state.isFull) state.inShort()?.let { OnPicture(it) }
        }
        if (camera.hasFailed) return@Box
        Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(16.dp)) {
            camera.setTorch?.let { TorchButton(camera.torchIsOn, it, Modifier.align(Alignment.CenterStart)) }
            Shutter(state.isTakingPhoto || state.photo != null, camera.takePhoto, Modifier.align(Alignment.Center))
        }
    }

private fun ShelvesState.inShort(): String? = if (photo != null) "Reading the photo" else when (hint) {
    null -> null
    ShelvesHint.MOVE_CLOSER -> "Move closer, about 30 cm from the labels"
    ShelvesHint.TRY_PHOTO -> "Can’t read these labels. Try a barcode or a photo"
    ShelvesHint.PHOTO_FAILED -> "The photo did not work. Try again"
    ShelvesHint.NOTHING_IN_PHOTO -> "Nothing could be read in the photo. Move closer and try again"
}

// --- the panel ------------------------------------------------------------------------------------------------------

@Composable
private fun Panel(state: ShelvesState, actions: ShelvesActions, aisleActions: AisleActions, camera: CameraControls?) = Column(Modifier.fillMaxSize()) {
    Where(state, aisleActions)
    val questions = questionsOf(state, actions, aisleActions)
    if (state.finds.isEmpty() && questions.isEmpty()) Advice(camera, Modifier.weight(1f)) else FindList(state, actions, questions, Modifier.weight(1f))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp), Arrangement.spacedBy(8.dp)) {
        SideButton("Type a product", { actions.open(ShelvesSheet.Type()) }, Modifier.weight(1f))
        // The answer to the question says where the user is.
        if (state.aisle.aisle != null && state.aisle.question == null) MainButton("Next: ${state.aisle.next}", { aisleActions.goTo(state.aisle.next) }, Modifier.weight(1f))
    }
}

/** Reads as one sentence with the aisle in it: "14 added in Aisle 4". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Where(state: ShelvesState, aisleActions: AisleActions) = FlowRow(
    Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 4.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
) {
    val aisle = state.aisle.aisle?.name
    val count = state.addedHere
    Text(
        if (aisle == null) "$count added" else if (count == 0) "Adding to" else "$count added in",
        Modifier.semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
            contentDescription = if (aisle == null) "$count added without an aisle" else "$count added in $aisle"
        },
        style = MaterialTheme.typography.headlineMedium,
    )
    AisleButton(state.aisle, aisleActions::open)
}

@Composable
private fun Advice(camera: CameraControls?, modifier: Modifier) = Column(
    modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(PaddingValues(horizontal = 16.dp, vertical = 12.dp)),
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    val (title, text) = when {
        camera == null -> "Type what stands here" to "What you add shows here, and can be found on the map from then on."
        camera.hasFailed -> "The camera did not open" to "Close other apps that use it. Then leave this page and open it again. Or type the products."
        else -> "Point at the shelf labels" to "Products show here once they are read. Barcodes work too, on labels and on packs."
    }
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
