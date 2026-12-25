package app.aisle.ui.map

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.core.map.Certainty
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val GLOW_MILLIS = 1_800L

@Composable
internal fun RouteView(ready: MapState.Ready, target: Target?, lit: Lit?, actions: MapActions, below: @Composable () -> Unit = {}) {
    val scroll = rememberScrollState()
    val geometry = rememberRouteGeometry()
    var shown by remember { mutableStateOf<String?>(null) }
    var seenHere by rememberSaveable { mutableStateOf<String?>(null) }
    val density = LocalDensity.current
    val above = with(density) { 90.dp.roundToPx() }
    val atTop = with(density) { 40.dp.roundToPx() }

    suspend fun bringUp(id: String, isGentle: Boolean = true, isToTop: Boolean = false) {
        // On the way in there is nothing measured yet.
        snapshotFlow { geometry.lines != null && scroll.maxValue < Int.MAX_VALUE }.first { it }
        val y = geometry.lines?.stops?.get(id)?.y ?: return
        val isInView = y in scroll.value + above / 2..scroll.value + scroll.viewportSize - above
        when {
            isToTop -> scroll.animateScrollTo((y - atTop).coerceAtLeast(0))
            isInView -> Unit
            isGentle -> scroll.animateScrollTo((y - above).coerceAtLeast(0))
            else -> scroll.scrollTo((y - above).coerceAtLeast(0))
        }
    }
    // Opens at the place where the user was last, but does not take the map from under someone who scrolled.
    LaunchedEffect(ready.map.lastHere) {
        val here = ready.map.lastHere
        if (here != null && here != seenHere) bringUp(here, isGentle = seenHere != null)
        seenHere = here
    }
    LaunchedEffect(target) {
        val id = target?.id ?: return@LaunchedEffect
        bringUp(id, isGentle = true)
        shown = id
        delay(GLOW_MILLIS)
        shown = null
    }
    // To the top, because the sheet about it covers the rest.
    LaunchedEffect(lit?.sectionId) { if (lit != null) bringUp(lit.sectionId, isToTop = true) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        RouteMap(ready, geometry, setOfNotNull(shown, lit?.sectionId), { actions.open(MapSheet.Section(it)) }, Modifier.fillMaxWidth())
        Key(ready)
        below()
        // So that the last stops can move up there too.
        if (lit?.isUnderSheet == true) Spacer(Modifier.height(with(density) { scroll.viewportSize.toDp() }))
    }
}

/** Says in words what the marks mean, and only the ones that are on this map. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Key(ready: MapState.Ready) {
    val certainties = ready.stops.map { it.section.certainty }.toSet()
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (Certainty.SKETCH in certainties) KeyEntry("Still a sketch") { StopMark(Certainty.SKETCH, 0, isHere = false, isStale = false, it) }
        if (Certainty.LIKELY in certainties) KeyEntry("Two trips agree") { StopMark(Certainty.LIKELY, 0, isHere = false, isStale = false, it) }
        if (Certainty.SETTLED in certainties) KeyEntry("Settled") { StopMark(Certainty.SETTLED, 0, isHere = false, isStale = false, it) }
        if (ready.stops.any { it.toGet.isNotEmpty() }) {
            KeyEntry("Things on your list") { StopMark(Certainty.LIKELY, 2, isHere = false, isStale = false, it.clearAndSetSemantics {}) }
        }
    }
}

@Composable
private fun KeyEntry(text: String, mark: @Composable (Modifier) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        mark(Modifier.size(44.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What someone wants to know in a second: where the next thing is, and what the map cannot help with. */
@Composable
internal fun Strip(ready: MapState.Ready, actions: MapActions, onGo: (String) -> Unit) {
    val next = ready.next
    if (next == null && ready.missing.isEmpty() && !ready.isAllPicked) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (next != null) {
                StripRow("show it on the map", { onGo(next.stop.id) }) {
                    Text("Next: ${next.stop.section.label}", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(
                        listOfNotNull(next.stop.section.aisle?.name, next.whereabouts()).joinToString(". ") + ". ${names(next.stop.toGet.map { it.name }, most = 4)}",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (ready.isAllPicked) {
                Text("Everything is in the trolley", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            }
            if (ready.missing.isNotEmpty()) {
                if (next != null) HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                StripRow("see them all", { actions.open(MapSheet.NotFound) }) {
                    Text(
                        "Not found here yet: " + ready.missing.joinToString(", ") { it.item.name },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun StripRow(does: String, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = does, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), content = content)
        Icon(Icons.AutoMirrored.Default.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
