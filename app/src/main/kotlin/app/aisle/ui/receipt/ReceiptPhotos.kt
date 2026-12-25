package app.aisle.ui.receipt

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton
import app.aisle.ui.components.money
import app.aisle.ui.shelf.CameraControls
import app.aisle.ui.shelf.TorchButton

/** What the user can do with a receipt once photos were read. */
interface ReceiptActions {
    fun addPhoto()
    fun retake()
    fun check()
    fun editLine(index: Int)
    fun setLinePrice(price: String)
    fun cancelEdit()
    fun saveLine()
    fun removeLine()
    fun putLineBack()
    fun usePrices()
    fun skipPrices()
    fun finishTrip(keepUnticked: Boolean)
    fun notSavedSeen()
}

/** The camera with what to photograph. */
@Composable
fun ReceiptAim(state: ReceiptState, camera: CameraControls, onBack: () -> Unit, livePicture: @Composable () -> Unit) = Column(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
        val photo = state.photo
        if (photo == null) livePicture() else Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = 0.6f)
        IconButton(onBack, Modifier.statusBarsPadding().padding(8.dp).size(48.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
        }
        if (photo != null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), color = Color.White)
        } else if (!camera.hasFailed) {
            camera.setTorch?.let { TorchButton(camera.torchIsOn, it, Modifier.align(Alignment.BottomStart).padding(16.dp)) }
        }
    }
    val isFirst = state.parts.isEmpty()
    val last = state.parts.lastOrNull()?.lastLine
    val (title, text) = when {
        camera.hasFailed -> "The camera did not open" to "Close other apps that use it. Then leave this page and open it again."
        state.photo != null -> "Reading the receipt" to "This takes a moment."
        state.problem == PhotoProblem.NOTHING_READ -> "No prices could be read" to "Flatten the receipt in good light, and hold the phone closer so that it fills the picture."
        state.problem == PhotoProblem.NOT_TAKEN -> "The photo did not work" to "Hold the phone still and try again."
        isFirst -> "Photograph the receipt" to "Lay it flat, with the top at the top. Take a long receipt in several photos that overlap."
        last != null -> "Photograph the next part" to "Start a little above the last line read: ${last.name}, ${money(last.totalCents)}."
        else -> "Photograph the next part" to "Start a little above where the last photo ended."
    }
    Column(
        // The picture matters more than the words, so with very large text the words scroll.
        Modifier.fillMaxWidth().heightIn(max = 300.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(4.dp),
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
        MainButton("Take photo", camera.takePhoto, Modifier.fillMaxWidth(), enabled = state.photo == null && !state.isTakingPhoto && !camera.hasFailed)
    }
}

/** What the photos gave so far, and what to do next. */
@Composable
fun ReceiptParts(state: ReceiptState, actions: ReceiptActions, onBack: () -> Unit) = Column(Modifier.fillMaxSize().statusBarsPadding()) {
    TitleBar("Receipt", onBack)
    val hasTotal = state.parts.any { it.hasTotal }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(lines(state.linesRead) + " read", style = MaterialTheme.typography.displaySmall)
            Text(
                if (hasTotal) "The total was read too, so this looks like the whole receipt."
                else "The total was not read yet. If the receipt goes on, photograph the next part.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (state.parts.size > 1) {
            Column(Modifier.padding(top = 8.dp)) {
                state.parts.forEachIndexed { i, part ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                        Text("Photo ${i + 1}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(lines(part.lines) + if (part.hasTotal) " and the total" else "", style = MaterialTheme.typography.bodyLarge)
                    }
                    if (i < state.parts.lastIndex) HorizontalDivider()
                }
            }
            Text("Lines that are on two photos are counted once in the check.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
    Buttons {
        val more = "Add another photo"
        if (hasTotal) MainButton("Check it", actions::check, Modifier.fillMaxWidth(), !state.isBusy) else MainButton(more, actions::addPhoto, Modifier.fillMaxWidth(), !state.isBusy)
        if (hasTotal) SideButton(more, actions::addPhoto, Modifier.fillMaxWidth(), !state.isBusy) else SideButton("Check it", actions::check, Modifier.fillMaxWidth(), !state.isBusy)
        SideButton(if (state.retakesAll) "Start again" else "Retake the last photo", actions::retake, Modifier.fillMaxWidth(), !state.isBusy)
    }
}

private fun lines(n: Int) = if (n == 1) "1 line" else "$n lines"

@Composable
internal fun TitleBar(title: String, onBack: () -> Unit) = Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onBack, Modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
}

/** What to do next, always in reach at the bottom. */
@Composable
internal fun Buttons(content: @Composable () -> Unit) = Surface(color = MaterialTheme.colorScheme.background) {
    Column {
        HorizontalDivider()
        Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(8.dp)) { content() }
    }
}
