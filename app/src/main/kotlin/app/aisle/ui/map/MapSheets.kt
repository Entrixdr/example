package app.aisle.ui.map

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import app.aisle.core.map.MapProduct
import app.aisle.core.map.MapSection
import app.aisle.data.ListItem
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.money

/** [onGo] shows a stop on the route. */
@Composable
internal fun MapSheets(ready: MapState.Ready, actions: MapActions, onProduct: (MapProduct) -> Unit, onGo: (String) -> Unit) {
    val close = { actions.open(null) }
    when (val sheet = ready.sheet) {
        null -> Unit
        is MapSheet.Section -> ready.stop(sheet.id)?.let { stop -> AisleSheet(stop.section.label, close) { SectionProducts(stop, ready, actions, onProduct) } }
        MapSheet.Sections -> AisleSheet("Sections", close) { Sections(ready, actions) }
        MapSheet.NotFound -> AisleSheet("Not found here yet", close) { NotFound(ready.missing, actions, onGo) }
    }
}

/** Without the products of [except], for when they are on the sheet already. */
@Composable
internal fun SectionProducts(stop: Stop, ready: MapState.Ready, actions: MapActions, onProduct: (MapProduct) -> Unit, except: Set<String> = emptySet()) {
    val section = stop.section
    Column {
        if (except.isEmpty()) section.aisle?.let { Text(it.name, style = MaterialTheme.typography.headlineSmall) }
        Quiet(
            "Stop ${stop.number} of ${ready.stops.size}. ${section.certainty.inWords()}" +
                if (section.isStale) " Not seen lately, so it may have moved." else "",
        )
    }
    val seen = section.products.associateBy { it.itemKey }
    val listed = (stop.toGet + stop.picked).filter { it.key !in except }
    if (listed.isNotEmpty()) {
        Column {
            Heading("On your list")
            // A ticked item stays where it was, so the next one does not move up under the thumb.
            for (item in listed.sortedBy { it.id }) key(item.id) {
                TickRow(item, seen[item.key]?.let { lastSeen(it, ready.nowMillis) } ?: likeIt(item, section, ready.nowMillis) ?: lastTime(item), actions)
            }
        }
    }
    val onList = listed.mapTo(HashSet()) { it.key }
    val others = section.products.filter { it.itemKey !in onList && it.itemKey !in except }
    if (others.isNotEmpty()) {
        Column {
            Heading(if (listed.isEmpty() && except.isEmpty()) "Seen here" else "Also seen here")
            for (product in others) key(product.itemKey) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    TwoLines(
                        product.name, lastSeen(product, ready.nowMillis),
                        Modifier.weight(1f).clickable(onClickLabel = "say more or put it right", role = Role.Button) { onProduct(product) },
                    )
                    SmallButton("Add", "Add ${product.name} to your list") { actions.add(product.name) }
                }
            }
        }
    }
}

/** For "custard" on the list the custards on the shelf, so there is a price to go by. */
@Composable
private fun likeIt(item: ListItem, section: MapSection, nowMillis: Long): String? {
    val words = item.key.split(' ')
    val product = section.products.filter { it.itemKey.split(' ').containsAll(words) }.maxByOrNull { it.lastSeenAtMillis }
    return product?.let { "${it.name}, ${lastSeen(it, nowMillis)}" }
}

@Composable
private fun lastTime(item: ListItem): String? = item.priceCents?.let { if (item.priceIsRemembered) "${money(it)} last time" else money(it) }

@Composable
private fun NotFound(missing: List<Missing>, actions: MapActions, onGo: (String) -> Unit) {
    Quiet("Scan the shelf or tick them off when you find them, and they go on the map.")
    Column {
        for ((item, near) in missing) key(item.id) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TickRow(item, near?.let { "probably near ${it.section.inAisle()}" }, actions, Modifier.weight(1f))
                if (near != null) SmallButton("Show", "Show ${near.section.label} on the map") { onGo(near.id) }
            }
        }
    }
}

/** The whole map in words, for those who cannot use the drawing. */
@Composable
private fun Sections(ready: MapState.Ready, actions: MapActions) {
    Quiet("From the door on, in the order you walk past them.")
    Column {
        for (stop in ready.stops) key(stop.id) {
            val description = spoken(stop, ready.stops.size, stop == ready.here)
            Row(
                Modifier.fillMaxWidth()
                    .clickable(onClickLabel = "see what is here", role = Role.Button) { actions.open(MapSheet.Section(stop.id)) }
                    .clearAndSetSemantics { contentDescription = description }
                    .heightIn(min = 56.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StopMark(stop.section.certainty, stop.toGet.size, stop == ready.here, stop.section.isStale, Modifier.size(MarkSize))
                val details = listOfNotNull(
                    stop.section.aisle?.name,
                    "You were last here".takeIf { stop == ready.here },
                    if (stop.toGet.isEmpty()) null else names(stop.toGet.map { it.name }, most = 4),
                    NOT_LATELY.takeIf { stop.section.isStale },
                    "not on the shape yet".takeIf { ready.view == MapView.SHAPE && ready.shape.spotOf(stop.id) == null },
                )
                TwoLines(stop.section.label, details.joinToString(". ").ifEmpty { null }, Modifier.weight(1f))
            }
        }
    }
}

/** Ticks like the list does, but asks for no price: that is for when both hands are free. */
@Composable
internal fun TickRow(item: ListItem, detail: String?, actions: MapActions, modifier: Modifier = Modifier) {
    val isPicked = item.pickedAtMillis != null
    val name = if (item.quantity > 1) "${item.quantity} × ${item.name}" else item.name
    Row(
        modifier.fillMaxWidth()
            .clickable(onClickLabel = if (isPicked) "put back on the list" else "put in the trolley", role = Role.Checkbox) {
                if (isPicked) actions.putBack(item.id) else actions.tick(item.id)
            }
            .semantics {
                toggleableState = if (isPicked) ToggleableState.On else ToggleableState.Off
                stateDescription = if (isPicked) "in the trolley" else "to get"
            }
            .heightIn(min = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isPicked) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
        } else {
            Box(Modifier.size(28.dp).border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
        }
        TwoLines(name, if (isPicked) "in the trolley" else detail, Modifier.weight(1f))
    }
}

@Composable
internal fun SmallButton(text: String, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(onClick, modifier.heightIn(min = 48.dp).semantics { contentDescription = description }) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun Heading(text: String) = Text(
    text,
    Modifier.padding(bottom = 2.dp).semantics { heading() },
    style = MaterialTheme.typography.titleLarge,
    color = MaterialTheme.colorScheme.primary,
)

@Composable
internal fun Quiet(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun TwoLines(title: String, detail: String?, modifier: Modifier) {
    Column(modifier.padding(vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
