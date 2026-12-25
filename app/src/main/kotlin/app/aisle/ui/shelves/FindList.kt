package app.aisle.ui.shelves

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.data.FailReason
import app.aisle.ui.aisles.AisleActions
import app.aisle.ui.aisles.AisleQuestion
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton

/** What the user has to see before the list goes on, by what it is about. */
@Composable
internal fun questionsOf(state: ShelvesState, actions: ShelvesActions, aisleActions: AisleActions): Map<String, @Composable () -> Unit> = buildMap {
    if (state.isFull) put("full") { Full(actions::tryAgain) }
    if (state.aisle.question != null) put("moved on") { AisleQuestion(state.aisle, aisleActions) }
    state.together?.let { put("together") { TogetherQuestion(it, actions) } }
}

/** Newest first. Someone who has scrolled down keeps what they are looking at. */
@Composable
internal fun FindList(state: ShelvesState, actions: ShelvesActions, questions: Map<String, @Composable () -> Unit>, modifier: Modifier) {
    val list = rememberLazyListState()
    // What was seen in two aisles is there twice when the user says that they are one, and a list with one id twice crashes.
    val finds = remember(state.finds) { state.finds.distinctBy { it.id } }
    val top = questions.keys.toList() to finds.firstOrNull()?.id
    val shown = remember { arrayOf(top) }
    SideEffect {
        if (shown[0] != top) {
            val isAsked = (top.first - shown[0].first.toSet()).isNotEmpty()
            shown[0] = top
            if (isAsked || !list.canScrollBackward) list.requestScrollToItem(0)
        }
    }
    LazyColumn(modifier.fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 8.dp)) {
        for ((about, question) in questions) item(about) { Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { question() } }
        items(finds, { it.id }) { find ->
            Column {
                when (find) {
                    is Find.Product -> ProductLine(find, actions)
                    is Find.Unnamed -> UnnamedLine(find, actions)
                }
                HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

private val Find.where get() = if (isWaiting) "Waits for your answer" else place ?: "No aisle"

@Composable
private fun ProductLine(product: Find.Product, actions: ShelvesActions) = Row(
    Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (product.status == FindStatus.TAKEN_BACK) {
        Named(product.name, "Not added", Modifier.weight(1f).padding(start = 16.dp), isGone = true)
        TextButton({ actions.putBack(product) }, Modifier.heightIn(min = 56.dp)) {
            Text("Put back", style = MaterialTheme.typography.labelLarge)
        }
        return@Row
    }
    Row(
        Modifier.weight(1f)
            .clickable(role = Role.Button, onClickLabel = "put the name right") {
                actions.open(ShelvesSheet.ChangeName(product.itemKey, product.aisleId, product.name))
            }
            .padding(start = 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Named(product.name, if (product.status == FindStatus.KNOWN) "${product.where}, known already" else product.where, Modifier.weight(1f))
        Icon(Icons.Default.Edit, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (product.status == FindStatus.NEW) TakeBack(product.name) { actions.takeBack(product) }
}

@Composable
private fun Named(name: String, detail: String, modifier: Modifier, isGone: Boolean = false) = Column(modifier.heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.Center) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        name, color = if (isGone) quiet else Color.Unspecified, maxLines = 3, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleMedium, textDecoration = if (isGone) TextDecoration.LineThrough else null,
    )
    Text(detail, color = quiet, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun TakeBack(what: String, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(56.dp)) { Icon(Icons.Default.Close, contentDescription = "Take back $what") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnnamedLine(barcode: Find.Unnamed, actions: ShelvesActions) = Column(Modifier.fillMaxWidth().padding(end = 4.dp, bottom = 12.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Named("Unknown barcode", "${barcode.digits}. ${barcode.where}", Modifier.weight(1f).padding(start = 16.dp))
        TakeBack("the barcode ${barcode.digits}") { actions.takeBack(barcode) }
    }
    val lookUp = barcode.lookUp
    lookUp.inWords()?.let {
        Text(it, Modifier.padding(start = 16.dp, end = 12.dp, bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
    }
    FlowRow(Modifier.padding(start = 16.dp, end = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        if (!lookUp.isNotListed) {
            SideButton(if (lookUp.isRunning) "Looking it up" else "Look it up", { actions.lookUp(barcode.digits) }, Modifier.weight(1f), enabled = !lookUp.isRunning)
        }
        SideButton("Type its name", { actions.open(ShelvesSheet.NameBarcode(barcode.digits)) }, Modifier.weight(1f), enabled = !lookUp.isRunning)
    }
}

private fun LookUp.inWords(): String? = when (failure) {
    null -> if (isNotListed) "The product list does not have it." else null
    FailReason.OFFLINE -> "There is no signal. Try again later, or type its name."
    FailReason.NO_ROOM -> "There is no signal, and not enough space on your phone to unpack its own product list."
    FailReason.BUSY -> "The product list only answers a few a minute. Wait a minute and try again."
    FailReason.SERVER -> "The product list is not answering. Try again later, or type its name."
}

@Composable
private fun Card(title: String, text: String?, color: Color, contentColor: Color, buttons: @Composable RowScope.() -> Unit) = Surface(
    Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color, contentColor = contentColor,
) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive }) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = buttons)
    }
}

@Composable
private fun Full(onTryAgain: () -> Unit) = MaterialTheme.colorScheme.let { scheme ->
    Card("Nothing more can be saved", "Your phone may be full. Make some space, and then try again.", scheme.errorContainer, scheme.onErrorContainer) {
        MainButton("Try again", onTryAgain, Modifier.weight(1f))
    }
}

/** For someone who picked the wrong aisle first, or remembered to change it too late. */
@Composable
private fun TogetherQuestion(together: Together, actions: ShelvesActions) = MaterialTheme.colorScheme.let { scheme ->
    val which = if (together.count == 1) "Is the last product in ${together.to} too?" else "Are the last ${together.count} products in ${together.to} too?"
    Card(which, "They are in ${together.from} now.".takeIf { together.count > 1 }, scheme.primaryContainer, scheme.onPrimaryContainer) {
        // Whoever walks on to an aisle with a name of its own is asked as well, so the strong button leaves everything where it is.
        SideButton("Yes, move ${if (together.count == 1) "it" else "them"}", { actions.moveTogether(true) }, Modifier.weight(1f))
        MainButton("No", { actions.moveTogether(false) }, Modifier.weight(1f))
    }
}
