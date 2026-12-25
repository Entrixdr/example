package app.aisle.ui.check

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton
import kotlinx.coroutines.delay

/** Products on the phone are found at once, so nothing is said until it has to come from the network. */
@Composable
internal fun LookingUpView(view: CheckView.LookingUp, notices: SnackbarHostState, actions: CheckActions) {
    var takesLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(400)
        takesLong = true
    }
    if (!takesLong) return
    Docked(notices, dock = { SideButton("Stop", actions.back, Modifier.fillMaxWidth()) }) {
        Column(
            Modifier.align(Alignment.Center).padding(24.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Text("Looking it up", style = MaterialTheme.typography.headlineMedium)
            Quiet(view.barcode)
        }
    }
}

@Composable
internal fun NoResultView(view: CheckView.NoResult, notices: SnackbarHostState, actions: CheckActions) {
    val (title, text) = view.why.inWords(view.barcode)
    Docked(
        notices,
        dock = {
            // What a photo says has to be kept as well.
            val isFull = view.why == Trouble.PHONE_FULL
            if (isFull) {
                MainButton("Try again", actions.tryAgain, Modifier.fillMaxWidth())
            } else {
                MainButton(
                    if (view.why == Trouble.PACKED_IN_SHOP) "Photograph the label" else "Photograph the ingredients",
                    actions.photographLabel, Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (view.why.mayPass) SideButton("Try again", actions.tryAgain, Modifier.weight(1f))
                SideButton("Scan next", actions.scanAnother, Modifier.weight(1f))
            }
        },
    ) {
        BackButton(actions.back)
        Column(
            Modifier.fillMaxSize().semantics { paneTitle = title }.verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom),
        ) {
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private val Trouble.mayPass get() = this == Trouble.NO_SIGNAL || this == Trouble.NO_ROOM || this == Trouble.BUSY || this == Trouble.SERVER

private fun Trouble.inWords(barcode: String): Pair<String, String> = when (this) {
    Trouble.NOT_LISTED -> "Not in the product list" to
        "Open Food Facts has nothing under $barcode. Photograph the ingredients on the packet, and Aisle checks those."
    Trouble.PACKED_IN_SHOP -> "Packed in the shop" to
        "This was packed in the shop, so its barcode means nothing elsewhere. Photograph the label, and Aisle checks the ingredients on it."
    Trouble.NO_SIGNAL -> "No signal" to
        "This product is not stored on your phone, so looking it up needs signal. Photograph the ingredients on the packet instead."
    Trouble.NO_ROOM -> "Not enough space" to
        "Aisle needs about 60 MB of free space to unpack its product list, and there is no signal to look this up. Make some space on your " +
        "phone, and then try again. Or photograph the ingredients on the packet."
    Trouble.BUSY -> "Too many lookups" to
        "The product list only answers a few a minute. Wait a minute and try again, or photograph the ingredients on the packet."
    Trouble.SERVER -> "The product list is not answering" to
        "The trouble is at their end, not on your phone. Try again later, or photograph the ingredients on the packet."
    Trouble.PHONE_FULL -> "Your phone may be full" to
        "Aisle could not keep this product. Make some space on your phone, and then try again."
}
