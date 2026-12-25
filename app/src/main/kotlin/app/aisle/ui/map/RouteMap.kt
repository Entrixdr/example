package app.aisle.ui.map

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aisle.core.map.Certainty
import app.aisle.core.map.MapLayout
import app.aisle.ui.components.AisleIcons
import app.aisle.ui.theme.TagFont
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val LineWidth = 12.dp

/** From the edge of the screen to the middle of the line where it turns. */
private val Turn = 18.dp

/** From the edge of the screen to the first column. */
private val Side = 34.dp
private val Bend = 24.dp
internal val MarkSize = 48.dp
private val RowGap = 18.dp
private val NarrowestStop = 100.dp

/** As many as fit without breaking most labels, and never fewer than two: one column would not wind. */
internal fun Density.columnsIn(width: Int): Int = ((width - 2 * Side.toPx()) / (NarrowestStop.toPx() * fontScale)).toInt().coerceIn(2, 6)

/** Where the route runs, and where it ran before the map last changed. Positions are of the middle of a stop's mark. */
@Stable
internal class RouteGeometry(private val scope: CoroutineScope) {
    @Immutable
    data class Lines(val columns: Int, val centres: List<Int>, val rows: List<Int>, val stops: Map<String, IntOffset>, val order: List<String>)

    var lines by mutableStateOf<Lines?>(null)
        private set
    private var before: Lines? = null

    /** From 0 when the map has just changed to 1 when everything is in its new place. */
    private var moved by mutableFloatStateOf(1f)
    private var moving: Job? = null

    /** Goes to [new] in a moment, or at once when the phone's animations are off or the screen was turned. */
    fun moveTo(new: Lines) {
        val old = lines
        if (old == new) return
        before = old?.takeIf { it.columns == new.columns && it.centres == new.centres }
            ?.let { it.copy(rows = new.rows.indices.map(::rowY), stops = it.stops.keys.associateWith(::centreOf)) }
        lines = new
        moving?.cancel()
        if (before == null) {
            moved = 1f
            return
        }
        moved = 0f
        moving = scope.launch { animate(0f, 1f, animationSpec = tween(MOVE_MILLIS, easing = FastOutSlowInEasing)) { value, _ -> moved = value } }
    }

    fun rowY(row: Int): Int {
        val rows = lines?.rows.orEmpty()
        val to = rows.getOrNull(row) ?: rows.lastOrNull() ?: 0
        return between(before?.rows?.getOrNull(row) ?: to, to)
    }

    fun centreOf(id: String): IntOffset {
        val to = lines?.stops?.get(id) ?: return IntOffset.Zero
        val from = before?.stops?.get(id) ?: return IntOffset(to.x, rowY(lines!!.rows.indexOf(to.y)))
        return IntOffset(between(from.x, to.x), between(from.y, to.y))
    }

    private fun between(from: Int, to: Int) = (from + (to - from) * moved).roundToInt()

    private companion object {
        const val MOVE_MILLIS = 500
    }
}

@Composable
internal fun rememberRouteGeometry(): RouteGeometry {
    val scope = rememberCoroutineScope()
    return remember { RouteGeometry(scope) }
}

/** The colours of the line. The surer the map is of a stretch, the deeper it is, so a shop fills in trip by trip. */
@Immutable
internal class RouteColours(surface: Color, private val primary: Color, isDark: Boolean, val onLine: Color) {
    private val sketch = lerp(surface, primary, if (isDark) 0.22f else 0.17f)
    private val likely = lerp(surface, primary, if (isDark) 0.34f else 0.30f)
    private val settled = lerp(surface, primary, if (isDark) 0.48f else 0.45f)

    /** The way from where the user was last to the next thing on the list. */
    val way get() = primary

    fun of(certainty: Certainty) = when (certainty) {
        Certainty.SKETCH -> sketch
        Certainty.LIKELY -> likely
        Certainty.SETTLED -> settled
    }
}

@Composable
internal fun routeColours(): RouteColours {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) { RouteColours(scheme.surface, scheme.primary, isDark = scheme.primary.red > 0.5f, scheme.surface) }
}

/** The shop as one line from the door past every section, like a line on a tube map. */
@Composable
internal fun RouteMap(ready: MapState.Ready, geometry: RouteGeometry, shown: Set<String>, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val colours = routeColours()
    val stops = ready.stops
    val here = ready.here
    val path = remember { Path() }
    val tagColour = MaterialTheme.colorScheme.inverseSurface
    Layout(
        contents = listOf(
            { for (stop in stops) key(stop.id) { StopCell(stop, stops.size, isHere = stop == here, isShown = stop.id in shown) { onOpen(stop.id) } } },
            { if (here != null) HereTag() },
            { DoorTag(ready.map.tripsUsed) },
        ),
        modifier = modifier.drawBehind {
            drawRoute(geometry, stops, here, ready.next, colours, path)
            if (here != null) drawTip(geometry.centreOf(here.id), tagColour, path)
        },
    ) { (cells, tags, doors), constraints ->
        val width = constraints.maxWidth
        val columns = columnsIn(width)
        val cellWidth = (width - 2 * Side.roundToPx()) / columns
        val centres = List(columns) { Side.roundToPx() + cellWidth * it + cellWidth / 2 }
        val half = MarkSize.roundToPx() / 2

        val measured = cells.map { it.measure(Constraints.fixedWidth(cellWidth)) }
        val tag = tags.firstOrNull()?.measure(Constraints(maxWidth = width))
        val door = doors.single().measure(Constraints.fixedWidth(width))

        val placed = MapLayout.place(ready.map, columns)
        val rowOf = { i: Int -> placed[i].row }
        val rows = ArrayList<Int>()
        var y = door.height
        for (row in measured.indices.groupBy(rowOf).toSortedMap().values) {
            if (here != null && row.any { stops[it] == here }) y += tag!!.height
            rows += y + half
            y += row.maxOf { measured[it].height } + RowGap.roundToPx()
        }
        geometry.moveTo(
            RouteGeometry.Lines(
                columns, centres, rows,
                stops.indices.associate { stops[it].id to IntOffset(centres[placed[it].column], rows[rowOf(it)]) },
                stops.map { it.id },
            ),
        )
        layout(width, y) {
            door.place(0, 0)
            measured.forEachIndexed { i, cell ->
                val centre = geometry.centreOf(stops[i].id)
                cell.place(centre.x - cellWidth / 2, centre.y - half)
            }
            if (here != null && tag != null) {
                val centre = geometry.centreOf(here.id)
                val gap = 4.dp.roundToPx()
                tag.place((centre.x - tag.width / 2).coerceIn(gap, (width - tag.width - gap).coerceAtLeast(gap)), centre.y - half - tag.height)
            }
        }
    }
}

@Composable
private fun StopCell(stop: Stop, of: Int, isHere: Boolean, isShown: Boolean, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val glow by animateColorAsState(if (isShown) scheme.primaryContainer else scheme.primaryContainer.copy(alpha = 0f), tween(400), label = "shown")
    val description = spoken(stop, of, isHere)
    val isWanted = stop.toGet.isNotEmpty()
    val label = if (isWanted || isHere) scheme.onSurface else scheme.onSurfaceVariant
    Column(
        Modifier.clip(MaterialTheme.shapes.large).background(glow)
            .clickable(onClickLabel = "see what is here", role = Role.Button, onClick = onOpen)
            .clearAndSetSemantics { contentDescription = description }
            .padding(bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StopMark(stop.section.certainty, stop.toGet.size, isHere, stop.section.isStale, Modifier.size(MarkSize))
        Text(
            stop.section.label,
            Modifier.padding(horizontal = 4.dp),
            style = StopLabel.copy(fontWeight = if (isWanted) FontWeight.Bold else FontWeight.SemiBold),
            color = if (stop.section.isStale) label.copy(alpha = 0.75f) else label,
            textAlign = TextAlign.Center,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
        stop.section.aisle?.let {
            Text(
                it.name,
                Modifier.padding(top = 2.dp).background(scheme.surfaceContainerHighest, MaterialTheme.shapes.extraSmall).padding(horizontal = 6.dp, vertical = 1.dp),
                style = StopItems,
                color = scheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isWanted) {
            // With large letters the number in the mark has to do, or the names would not fit.
            if (LocalDensity.current.fontScale < 1.3f) {
                Text(
                    onYourList(stop.toGet.size),
                    Modifier.padding(horizontal = 2.dp),
                    style = MaterialTheme.typography.bodySmall.copy(letterSpacing = 0.sp),
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Text(
                names(stop.toGet.map { it.name }, most = 3),
                Modifier.padding(horizontal = 2.dp),
                style = StopItems,
                color = scheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (stop.section.isStale) {
            Text(
                NOT_LATELY,
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private val StopLabel = TextStyle(fontFamily = TagFont, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 22.sp)
internal val StopItems = TextStyle(fontFamily = TagFont, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 19.sp)

/** A stop on the line. Its ring says how sure the map is, and the number in it how much of the list is here. */
@Composable
internal fun StopMark(certainty: Certainty, wanted: Int, isHere: Boolean, isStale: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val ring = if (isHere) scheme.inverseSurface else if (certainty == Certainty.SKETCH) scheme.outline else scheme.primary
    Box(
        modifier.drawBehind {
            val fade = if (isStale) 0.45f else 1f
            val radius = (if (wanted > 0) 19.dp else 11.dp).toPx()
            drawCircle(scheme.surface, radius + 2.dp.toPx())
            val width = when (certainty) {
                Certainty.SKETCH -> 2.dp
                Certainty.LIKELY -> 2.dp
                Certainty.SETTLED -> if (wanted > 0) 3.5.dp else 5.dp
            }.toPx()
            drawCircle(ring.copy(alpha = fade), radius - width / 2, style = Stroke(width, pathEffect = if (certainty == Certainty.SKETCH) dashes(radius) else null))
            if (wanted > 0) drawCircle(scheme.primary.copy(alpha = fade), 13.5.dp.toPx())
        },
        contentAlignment = Alignment.Center,
    ) {
        // The circle does not grow with the letters, so neither does the number.
        if (wanted > 0) {
            Text(
                if (wanted > 99) "99" else "$wanted",
                Modifier.clearAndSetSemantics {},
                color = scheme.onPrimary,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = fixed(19.dp), lineHeight = fixed(20.dp), fontWeight = FontWeight.Bold),
            )
        }
    }
}

@Composable
private fun fixed(size: Dp) = with(LocalDensity.current) { size.toSp() }

/** Eight dashes all the way round. */
private fun dashes(radius: Float): PathEffect {
    val eighth = (2 * Math.PI * radius / 8).toFloat()
    return PathEffect.dashPathEffect(floatArrayOf(eighth * 0.6f, eighth * 0.4f))
}

@Composable
private fun HereTag() {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.clearAndSetSemantics {}
            .padding(top = 2.dp, bottom = 8.dp)
            .background(scheme.inverseSurface, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text("You were last here", color = scheme.inverseOnSurface, style = MaterialTheme.typography.labelMedium)
    }
}

/** Sits on the line where it comes in from the top. */
@Composable
private fun DoorTag(trips: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = Turn - 14.dp, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).background(scheme.primary, MaterialTheme.shapes.small), Alignment.Center) {
            Icon(AisleIcons.Door, contentDescription = null, Modifier.size(20.dp), tint = scheme.onPrimary)
        }
        Text("Door", style = StopLabel, color = scheme.onSurface)
        Text(
            if (trips == 1) "A first sketch, from 1 trip" else "Drawn from $trips trips",
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.End,
        )
    }
}

/** From the tag to the stop it is about. Near the sides the tag cannot be right above it. */
private fun DrawScope.drawTip(stop: IntOffset, colour: Color, path: Path) {
    val end = stop.y - MarkSize.toPx() / 2 - 2.dp.toPx()
    val half = 7.dp.toPx()
    path.rewind()
    path.moveTo(stop.x - half, end - half)
    path.lineTo(stop.x + half, end - half)
    path.lineTo(stop.x.toFloat(), end)
    path.close()
    drawPath(path, colour)
}

private fun DrawScope.drawRoute(geometry: RouteGeometry, stops: List<Stop>, here: Stop?, next: Next?, colours: RouteColours, path: Path) {
    val lines = geometry.lines ?: return
    if (stops.isEmpty() || lines.order.size != stops.size) return
    val stroke = Stroke(LineWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val way = if (here != null && next != null) minOf(here.number, next.stop.number) until maxOf(here.number, next.stop.number) else IntRange.EMPTY

    fun rowOf(index: Int) = index / lines.columns
    fun turnX(row: Int) = if (row % 2 == 0) size.width - Turn.toPx() else Turn.toPx()

    // From the last stop to the first, so that the way to the next stop lies on top at both of its ends.
    val end = stops.lastIndex
    drawTail(geometry, stops[end], rowOf(end), (end + 1) % lines.columns == 0, ::turnX, colours, path)
    for (i in stops.indices.reversed()) {
        val to = geometry.centreOf(stops[i].id)
        path.rewind()
        if (i == 0) {
            path.moveTo(Turn.toPx(), 22.dp.toPx())
            path.lineTo(Turn.toPx(), to.y - Bend.toPx())
            path.quadraticTo(Turn.toPx(), to.y.toFloat(), Turn.toPx() + Bend.toPx(), to.y.toFloat())
            path.lineTo(to.x.toFloat(), to.y.toFloat())
        } else {
            val from = geometry.centreOf(stops[i - 1].id)
            path.moveTo(from.x.toFloat(), from.y.toFloat())
            if (rowOf(i - 1) != rowOf(i)) path.bend(from, to, turnX(rowOf(i - 1)), Bend.toPx())
            path.lineTo(to.x.toFloat(), to.y.toFloat())
        }
        val certainty = minOf(stops[i].section.certainty, stops[maxOf(0, i - 1)].section.certainty)
        drawPath(path, if (i in way) colours.way else colours.of(certainty), style = stroke)
        if (i > 0 && rowOf(i - 1) == rowOf(i)) drawArrow(geometry.centreOf(stops[i - 1].id), to, colours.onLine, path)
    }
}

private fun Path.bend(from: IntOffset, to: IntOffset, turnX: Float, radius: Float) {
    val back = if (turnX > from.x) -radius else radius
    val r = minOf(radius, (to.y - from.y) / 2f).coerceAtLeast(0f)
    lineTo(turnX + back, from.y.toFloat())
    quadraticTo(turnX, from.y.toFloat(), turnX, from.y + r)
    lineTo(turnX, to.y - r)
    quadraticTo(turnX, to.y.toFloat(), turnX + back, to.y.toFloat())
}

/** Every other row runs from right to left, so the line says which way it goes. */
private fun DrawScope.drawArrow(from: IntOffset, to: IntOffset, colour: Color, path: Path) {
    if (from.y != to.y) return
    val x = (from.x + to.x) / 2f
    val y = to.y.toFloat()
    val size = 3.dp.toPx() * if (to.x > from.x) 1 else -1
    path.rewind()
    path.moveTo(x - size, y - 3.dp.toPx())
    path.lineTo(x + size / 2, y)
    path.lineTo(x - size, y + 3.dp.toPx())
    drawPath(path, colour, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** The line goes on a little, because there is more shop than anyone has scanned. */
private fun DrawScope.drawTail(
    geometry: RouteGeometry, last: Stop, row: Int, isRowFull: Boolean, turnX: (Int) -> Float, colours: RouteColours, path: Path,
) {
    val from = geometry.centreOf(last.id)
    val turn = turnX(row)
    val ahead = if (turn > from.x) 1 else -1
    val gap = 11.dp.toPx()
    val colour = colours.of(Certainty.SKETCH)
    for (i in 0..2) {
        val along = 32.dp.toPx() + i * gap
        val x = from.x + ahead * along
        if (isRowFull && ahead * (turn - x) < 0) break
        drawCircle(colour.copy(alpha = 1f - i * 0.28f), (4.5f - i * 0.8f).dp.toPx(), Offset(x, from.y.toFloat()))
    }
}
