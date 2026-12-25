package app.aisle.ui.map

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aisle.core.map.Certainty
import app.aisle.core.walk.FloorPlan
import app.aisle.core.walk.SectionSpot
import app.aisle.ui.components.AisleIcons
import app.aisle.ui.components.MainButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

internal fun Shape.spotOf(id: String): SectionSpot? = (plan as? FloorPlan.Ready)?.spots?.find { it.sectionId == id }

/** The shop as the user's steps draw it, once they agree. Until then what is missing. */
@Composable
internal fun ShapeView(ready: MapState.Ready, target: Target?, lit: Lit?, actions: MapActions) {
    val shape = ready.shape
    if (shape.hasFailed || ready.hasFailed) return Page {
        Title("The shape could not be drawn")
        Words("Aisle tries again when there is something new to draw.")
        TrackingNow(shape.tracking, actions)
    }
    when (val plan = shape.plan) {
        null -> Page { Words("Working out the shape") }
        is FloorPlan.Ready -> PlanPage(ready, plan, target, lit, actions)
        is FloorPlan.NotYet -> when (shape.tracking) {
            Tracking.IMPOSSIBLE -> Page {
                Title("This phone cannot do it")
                Words("It has no sensors that count steps and feel turns, so it cannot draw the shape of a shop. Route works without them.")
            }
            Tracking.OFF -> Offer(shape.refusal, actions)
            else -> NotYet(plan, shape.tracking, actions)
        }
    }
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    content = content,
)

@Composable
private fun Title(text: String) = Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)

@Composable
private fun Words(text: String) = Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Offer(refusal: Refusal?, actions: MapActions) = Page {
    Footsteps(Modifier.fillMaxWidth().height(150.dp))
    when (refusal) {
        null -> {
            Title("See the shop’s real shape")
            Words("Aisle counts your steps and turns during a trip to work out where the shelves are, without using your location.")
            Words("The phone can show a notification while it counts. You can stop it there or here.")
            MainButton("Turn on step tracking", actions.turnOnTracking, Modifier.fillMaxWidth())
        }
        Refusal.CAN_ASK_AGAIN -> {
            Title("Steps are not being counted")
            Words("For that the phone has to allow physical activity. Route works without it.")
            MainButton("Ask again", actions.turnOnTracking, Modifier.fillMaxWidth())
        }
        Refusal.ONLY_IN_SETTINGS -> {
            Title("Steps are not being counted")
            Words("To change that, allow physical activity for Aisle in the phone’s settings. Route works without it.")
            MainButton("Open the phone’s settings", actions.openPhoneSettings, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun NotYet(plan: FloorPlan.NotYet, tracking: Tracking, actions: MapActions) = Page {
    TripCount(plan, Modifier.fillMaxWidth().height(56.dp))
    Title("Not enough trips yet")
    Words(
        when (plan.trackedTrips) {
            0 -> "No finished trip was tracked yet. The shape takes about ${plan.moreTrips}."
            1 -> "1 trip tracked so far. The shape takes about ${plan.moreTrips} more."
            else -> "${plan.trackedTrips} trips tracked so far. The shape takes about ${plan.moreTrips} more."
        },
    )
    Words("It comes sooner when you keep the phone in your hand, and scan a shelf in a few different parts of the shop on each trip.")
    TrackingNow(tracking, actions)
}

@Composable
private fun TrackingNow(tracking: Tracking, actions: MapActions) {
    val words = trackingInWords(tracking) ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(words, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        if (tracking == Tracking.RUNNING) WordButton("Stop", actions.stopTracking)
    }
}

@Composable
private fun WordButton(text: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.heightIn(min = 48.dp)) { Text(text, style = MaterialTheme.typography.labelLarge) }

private fun trackingInWords(tracking: Tracking) = when (tracking) {
    Tracking.RUNNING -> "Tracking your steps on this trip."
    Tracking.WAITING -> "Tracking starts with your next shelf scan or tick."
    Tracking.STOPPED -> "Tracking is stopped for this trip. The next one is tracked again."
    Tracking.OFF, Tracking.IMPOSSIBLE -> null
}

/** Trips as stops on the way to a shape: done ones filled, ones still to come dashed. */
@Composable
private fun TripCount(plan: FloorPlan.NotYet, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colours = routeColours()
    Spacer(
        modifier.drawBehind {
            val done = plan.trackedTrips.coerceAtMost(6)
            val all = done + plan.moreTrips.coerceAtMost(4)
            val gap = minOf(64.dp.toPx(), (size.width - 30.dp.toPx()) / maxOf(1, all - 1))
            val y = size.height / 2
            fun at(i: Int) = Offset(15.dp.toPx() + i * gap, y)
            if (all > 1) drawLine(colours.of(Certainty.SKETCH), at(0), at(all - 1), 12.dp.toPx(), StrokeCap.Round)
            if (done > 1) drawLine(scheme.primary, at(0), at(done - 1), 12.dp.toPx(), StrokeCap.Round)
            for (i in 0 until all) {
                drawCircle(scheme.surface, 15.dp.toPx(), at(i))
                if (i < done) drawCircle(scheme.primary, 12.dp.toPx(), at(i))
                else {
                    val dash = PathEffect.dashPathEffect(floatArrayOf(5.6.dp.toPx(), 3.8.dp.toPx()))
                    drawCircle(scheme.outline, 12.dp.toPx(), at(i), style = Stroke(2.dp.toPx(), pathEffect = dash))
                }
            }
        },
    )
}

/** A trail that turns at right angles, the way people go round a shop. */
@Composable
private fun Footsteps(modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colours = routeColours()
    Spacer(
        modifier.drawBehind {
            val step = 15.dp.toPx()
            val block = Size(74.dp.toPx(), 26.dp.toPx())
            val round = CornerRadius(9.dp.toPx())
            for ((x, y) in listOf(0.24f to 0.42f, 0.24f to 0.8f, 0.66f to 0.42f, 0.66f to 0.8f)) {
                val at = Offset(size.width * x - block.width / 2, size.height * y - block.height / 2)
                drawRoundRect(colours.of(Certainty.SKETCH).copy(alpha = 0.45f), at - Offset(7f, 7f), Size(block.width + 14f, block.height + 14f), round)
                drawRoundRect(colours.of(Certainty.LIKELY), at, block, round)
            }
            val left = 10.dp.toPx()
            val top = size.height * 0.1f
            val middle = size.width * 0.45f
            val bottom = size.height
            var side = 1
            fun foot(x: Float, y: Float, isUpright: Boolean) {
                val off = 3.5.dp.toPx() * side
                side = -side
                val foot = if (isUpright) Size(4.dp.toPx(), 8.dp.toPx()) else Size(8.dp.toPx(), 4.dp.toPx())
                val at = if (isUpright) Offset(x + off, y) else Offset(x, y + off)
                drawOval(scheme.primary, at - Offset(foot.width / 2, foot.height / 2), foot)
            }
            var y = bottom - step
            while (y > top) { foot(left, y, true); y -= step }
            var x = left + step / 2
            while (x < middle) { foot(x, top, false); x += step }
            y = top + step / 2
            while (y < bottom - step) { foot(middle, y, true); y += step }
        },
    )
}

@Composable
private fun PlanPage(ready: MapState.Ready, plan: FloorPlan.Ready, target: Target?, lit: Lit?, actions: MapActions) {
    val density = LocalDensity.current
    val bounds = remember(plan) { PlanBounds.of(plan.spots) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Where there is little height the drawing takes it all, and the words are below it.
        val isShort = maxHeight < 460.dp
        // Names have one line more when they say the aisle too.
        val hasTallNames = !isShort && ready.stops.any { it.section.aisle != null }
        val camera = remember(bounds, density, hasTallNames) {
            with(density) {
                val letters = 20.dp.toPx() * fontScale
                val more = if (hasTallNames) letters else 0f
                PlanCamera(
                    bounds,
                    PlanMargins(side = 48.dp.toPx() * fontScale.coerceIn(1f, 1.4f), top = 26.dp.toPx() + letters + more, bottom = 20.dp.toPx() + 2 * letters + more, door = 20.dp.toPx()),
                    largestScale = 56.dp.toPx(),
                )
            }
        }
        val drawing = if (isShort) Modifier.height((maxHeight - 60.dp).coerceAtLeast(240.dp)) else Modifier
        Column(if (isShort) Modifier.fillMaxSize().verticalScroll(rememberScrollState()) else Modifier.fillMaxSize()) {
            PlanCanvas(ready, plan, camera, target, lit, actions, (if (isShort) drawing else Modifier.weight(1f)).fillMaxWidth())
            PlanTools(camera, actions)
            PlanWords(ready, actions)
        }
    }
}

@Composable
private fun PlanWords(ready: MapState.Ready, actions: MapActions) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        Text(
            "A sketch from your footsteps. Things can be a few metres out." +
                if (ready.shape.here != null) " The dot is about where you are." else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val absent = ready.stops.filter { ready.shape.spotOf(it.id) == null }
        if (absent.isNotEmpty()) {
            Text(
                "Not placed yet: ${names(absent.map { it.section.label }, most = 3)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TrackingLine(ready.shape, actions)
    }
}

@Composable
private fun TrackingLine(shape: Shape, actions: MapActions) {
    val mustAllow = shape.refusal == Refusal.ONLY_IN_SETTINGS
    val words = when {
        shape.tracking != Tracking.OFF -> trackingInWords(shape.tracking) ?: return
        mustAllow -> "Step tracking is off. Allow physical activity for Aisle in the phone’s settings."
        else -> "Step tracking is off, so new trips do not improve it."
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(words, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            shape.tracking == Tracking.RUNNING -> WordButton("Stop", actions.stopTracking)
            shape.tracking != Tracking.OFF -> Unit
            mustAllow -> WordButton("Open settings", actions.openPhoneSettings)
            else -> WordButton("Turn on", actions.turnOnTracking)
        }
    }
}

/** How big things are, and the ways to look closer that one thumb can manage. */
@Composable
private fun PlanTools(camera: PlanCamera, actions: MapActions) {
    val scope = rememberCoroutineScope()
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val density = LocalDensity.current
        val isMeasured by remember(camera) { derivedStateOf { camera.screen.width > 0 } }
        if (isMeasured) {
            val most = with(density) { 96.dp.toPx() }
            val metres by remember(camera, most) { derivedStateOf { scaleBarMetres(camera.scale, most) } }
            Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = "The bar is $metres metres long" }) {
                Text("$metres m", style = MaterialTheme.typography.bodySmall, color = ink)
                Canvas(Modifier.size(100.dp, 10.dp)) {
                    val end = metres * camera.scale
                    val y = 5.dp.toPx()
                    val tall = 4.dp.toPx()
                    drawLine(ink, Offset(0f, y), Offset(end, y), 2.dp.toPx())
                    drawLine(ink, Offset(1f, y - tall), Offset(1f, y + tall), 2.dp.toPx())
                    drawLine(ink, Offset(end, y - tall), Offset(end, y + tall), 2.dp.toPx())
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }
        Tool(AisleIcons.List, "List of sections") { actions.open(MapSheet.Sections) }
        Tool(AisleIcons.Fit, "Show the whole shop", enabled = !camera.isWhole) { scope.launch { camera.showAll() } }
        Tool(AisleIcons.Minus, "Zoom out", enabled = !camera.isWhole) { scope.launch { camera.zoomBy(1 / 1.6f) } }
        Tool(Icons.Default.Add, "Zoom in") { scope.launch { camera.zoomBy(1.6f) } }
    }
}

@Composable
private fun Tool(icon: ImageVector, does: String, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, Modifier.size(52.dp), enabled = enabled) { Icon(icon, contentDescription = does) }

/** A section with everything that is drawn for it, measured once. */
private class Block(val stop: Stop, val spot: SectionSpot, val isHere: Boolean, val whole: TextLayoutResult, val short: TextLayoutResult?, val count: TextLayoutResult?)

@Composable
private fun PlanCanvas(ready: MapState.Ready, plan: FloorPlan.Ready, camera: PlanCamera, target: Target?, lit: Lit?, actions: MapActions, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val colours = routeColours()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val glow = remember(scheme) {
        val ink = scheme.primary
        Brush.radialGradient(0.3f to ink.copy(alpha = 0.26f), 0.65f to ink.copy(alpha = 0.12f), 1f to ink.copy(alpha = 0f), center = Offset.Zero, radius = 1f)
    }
    val labelStyle = StopItems.copy(textAlign = TextAlign.Center, lineHeight = 17.sp)
    val countStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
    val here = ready.shape.here
    // The dot says more than the last shelf that was scanned, so there is only one of them.
    val lastHere = ready.map.lastHere.takeIf { here == null }
    val blocks = remember(ready.stops, lastHere, plan, scheme, density) {
        ready.stops.mapNotNull { stop ->
            val spot = plan.spots.find { it.sectionId == stop.id } ?: return@mapNotNull null
            measurer.block(stop, spot, stop.id == lastHere, density) { isStrong ->
                labelStyle.copy(
                    fontWeight = if (isStrong) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isStrong) scheme.onSurface else scheme.onSurfaceVariant,
                ) to countStyle.copy(color = scheme.onPrimary, fontSize = with(density) { 17.dp.toSp() })
            }
        }.sortedWith(compareByDescending<Block> { it.stop.id == ready.next?.stop?.id }.thenByDescending { it.stop.toGet.isNotEmpty() }.thenByDescending { it.isHere }.thenByDescending { it.spot.trips })
    }
    val names = remember(blocks) {
        PlanLabels(
            blocks.map { PlanName(it.spot.xMetres, it.spot.yMetres, it.whole.size.asSize(), it.short?.size?.asSize(), it.stop.toGet.isNotEmpty()) },
            gap = with(density) { 2.dp.toPx() },
        )
    }

    // The dot glides to where the user is thought to be now, instead of jumping every two seconds.
    val dot = remember { Animatable(Offset.Unspecified, Offset.VectorConverter) }
    LaunchedEffect(here) {
        val to = here?.let { Offset(it.xMetres.toFloat(), it.yMetres.toFloat()) } ?: Offset.Unspecified
        if (dot.value == Offset.Unspecified || to == Offset.Unspecified) dot.snapTo(to) else dot.animateTo(to)
    }

    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(target) {
        val spot = target?.let { ready.shape.spotOf(it.id) } ?: return@LaunchedEffect
        shown = spot.sectionId
        if (!camera.isWhole) camera.centreOn(spot.xMetres, spot.yMetres)
        delay(1_800)
        shown = null
    }
    val litSpot = lit?.sectionId?.let(ready.shape::spotOf)
    LaunchedEffect(lit?.sectionId) { if (litSpot != null && !camera.isWhole) camera.centreOn(litSpot.xMetres, litSpot.yMetres) }
    // The plan moves up behind the sheet, as far as it takes to see the section and its name.
    val free = freeAboveSheet()
    var top by remember { mutableFloatStateOf(0f) }
    val isLifted = lit?.isUnderSheet == true && free > 0
    val lift by animateFloatAsState(
        if (litSpot == null || !isLifted || camera.screen.width == 0) 0f
        else (top + camera.toScreen(litSpot.xMetres, litSpot.yMetres).y + with(density) { (60.dp * fontScale).toPx() } - free).coerceAtLeast(0f),
    )

    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(blocks)
    val summary = "Sketch of the shop with ${blocks.size} sections. The list of sections says the same in words."
    Box(
        modifier.clipToBounds().onGloballyPositioned { top = it.positionInWindow().y }.graphicsLayer { translationY = -lift }.onSizeChanged { camera.screen = it }
            .semantics { contentDescription = summary }
            .pointerInput(camera) { detectPinch(camera) }
            .pointerInput(camera) {
                detectTapGestures(onDoubleTap = { scope.launch { camera.showAll() } }) { tap ->
                    val nearest = latest.minByOrNull { (camera.toScreen(it.spot.xMetres, it.spot.yMetres) - tap).getDistanceSquared() }
                    val reach = maxOf(28.dp.toPx(), blockSize(camera.scale).width / 2)
                    if (nearest != null && (camera.toScreen(nearest.spot.xMetres, nearest.spot.yMetres) - tap).getDistance() <= reach) {
                        actions.open(MapSheet.Section(nearest.stop.id))
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (camera.screen.width == 0) return@Canvas
            val scale = camera.scale
            val size = blockSize(scale)
            for (block in blocks) drawSoftEdge(block, camera, size, glow)
            val at = if (here != null && dot.value != Offset.Unspecified) camera.toScreen(dot.value.x.toDouble(), dot.value.y.toDouble()) else null
            val covered = blocks.filterTo(ArrayList()) { it.count != null && at != null && isNear(camera, it, size, at) }
            for (block in blocks) drawBlock(block, camera, size, colours, scheme, isShown = block.stop.id == shown || block.stop.id == lit?.sectionId, hasCount = block !in covered)
            val placed = names.at(scale, size, camera.reach)
            placed.forEachIndexed { i, name ->
                if (name == null) return@forEachIndexed
                val text = if (name.isShort) blocks[i].short!! else blocks[i].whole
                drawText(text, topLeft = camera.toScreen(blocks[i].spot.xMetres, blocks[i].spot.yMetres) + name.from)
            }
            if (here != null && at != null) drawHere(at, (here.uncertaintyMetres * scale).toFloat(), scheme)
            for (block in covered) drawBadge(block, camera, size, placed[blocks.indexOf(block)], scheme)
        }
        if (camera.isWhole) {
            Row(Modifier.align(Alignment.BottomCenter).clearAndSetSemantics {}, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Icon(AisleIcons.Door, contentDescription = null, Modifier.size(18.dp), tint = scheme.primary)
                Text("Door side", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/** A finger that moves over the whole plan scrolls the page, since there is nowhere to move the plan to. */
private suspend fun PointerInputScope.detectPinch(camera: PlanCamera) = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false)
    var isPinching = false
    var zoomed = 1f
    var panned = Offset.Zero
    do {
        val event = awaitPointerEvent()
        if (event.changes.any { it.isConsumed }) break
        val by = event.calculateZoom()
        val pan = event.calculatePan()
        if (!isPinching) {
            zoomed *= by
            panned += pan
            val spread = abs(1 - zoomed) * event.calculateCentroidSize(useCurrent = false)
            isPinching = spread > viewConfiguration.touchSlop || (!camera.isWhole && panned.getDistance() > viewConfiguration.touchSlop)
        }
        val at = event.calculateCentroid(useCurrent = false)
        if (isPinching && at != Offset.Unspecified) {
            camera.pinch(at, pan, by)
            event.changes.forEach { if (it.positionChanged()) it.consume() }
        }
    } while (event.changes.any { it.pressed })
}

private fun TextMeasurer.block(
    stop: Stop, spot: SectionSpot, isHere: Boolean, density: Density,
    styles: (isStrong: Boolean) -> Pair<TextStyle, TextStyle>,
): Block {
    val (label, count) = styles(stop.toGet.isNotEmpty() || isHere)
    val widest = Constraints(maxWidth = with(density) { (92.dp * fontScale).roundToPx() })
    val aisle = stop.section.aisle?.name
    fun name(text: String) = measure(text, label, TextOverflow.Ellipsis, maxLines = if (aisle == null) 3 else 5, constraints = widest, density = density)
    val tail = if (isHere) "\nlast here" else ""
    // Where there is no room for both, the aisle says more to whoever is looking for the place.
    val short = (aisle ?: shorter(stop.section.label))?.let { name(it + tail) }
    val whole = name(stop.section.label).takeIf { it.lineCount <= 2 || short == null }
        ?.let { name(listOfNotNull(stop.section.label, aisle).joinToString("\n") + tail) }
    return Block(
        stop, spot, isHere, whole = whole ?: short!!, short = short,
        count = stop.toGet.size.takeIf { it > 0 }?.let { measure("$it", count, density = density) },
    )
}

private fun IntSize.asSize() = Size(width.toFloat(), height.toFloat())

/** A shelf of about two metres, but never too small to see and to hold a number. */
private fun Density.blockSize(pixelsPerMetre: Float): Size {
    val width = (2.2f * pixelsPerMetre).coerceIn(30.dp.toPx(), 76.dp.toPx())
    return Size(width, width * 0.74f)
}

/** The less the trips agree on where something is, the wider its edge runs out. [glow] is a circle of one pixel at the origin. */
private fun DrawScope.drawSoftEdge(block: Block, camera: PlanCamera, size: Size, glow: Brush) {
    val middle = camera.toScreen(block.spot.xMetres, block.spot.yMetres)
    val spread = (block.spot.spreadMetres.coerceIn(0.4, 4.0) * camera.scale).toFloat()
    withTransform({
        translate(middle.x, middle.y)
        scale(size.width * 0.6f + spread, size.height * 0.6f + spread, pivot = Offset.Zero)
    }) { drawCircle(glow, radius = 1f, center = Offset.Zero) }
}

private fun DrawScope.drawBlock(block: Block, camera: PlanCamera, size: Size, colours: RouteColours, scheme: ColorScheme, isShown: Boolean, hasCount: Boolean) {
    val middle = camera.toScreen(block.spot.xMetres, block.spot.yMetres)
    val corner = middle - Offset(size.width / 2, size.height / 2)
    val round = CornerRadius(size.height * 0.36f)
    val fill = if (block.count != null) scheme.primary else colours.of(Certainty.LIKELY)
    drawRoundRect(fill, corner, size, round)
    if (block.isHere || isShown) {
        val out = 4.dp.toPx()
        drawRoundRect(
            scheme.inverseSurface, corner - Offset(out, out), Size(size.width + 2 * out, size.height + 2 * out),
            CornerRadius(round.x + out), Stroke((if (isShown) 4.dp else 2.5.dp).toPx()),
        )
    }
    if (block.count != null && hasCount) drawCount(block.count, middle)
}

private fun DrawScope.drawCount(count: TextLayoutResult, middle: Offset) =
    drawText(count, topLeft = middle - Offset(count.size.width / 2f, count.size.height / 2f))

private fun DrawScope.isNear(camera: PlanCamera, block: Block, size: Size, at: Offset): Boolean {
    val away = camera.toScreen(block.spot.xMetres, block.spot.yMetres) - at
    return abs(away.x) < size.width / 2 + 4.dp.toPx() && abs(away.y) < size.height / 2 + 4.dp.toPx()
}

/** The number on a corner of the block, away from its name, where the dot is in the way of it. */
private fun DrawScope.drawBadge(block: Block, camera: PlanCamera, size: Size, name: PlacedName?, scheme: ColorScheme) {
    val isNameRight = name != null && name.from.x > 0
    val isNameAbove = name != null && name.from.y < -size.height / 2
    val corner = camera.toScreen(block.spot.xMetres, block.spot.yMetres) +
        Offset(size.width / 2 * if (isNameRight) -1 else 1, size.height / 2 * if (isNameAbove) 1 else -1)
    drawCircle(scheme.surface, 14.dp.toPx(), corner)
    drawCircle(scheme.primary, 12.dp.toPx(), corner)
    drawCount(block.count!!, corner)
}

private fun DrawScope.drawHere(at: Offset, reach: Float, scheme: ColorScheme) {
    val ink: Color = scheme.inverseSurface
    drawCircle(ink.copy(alpha = 0.08f), reach, at)
    drawCircle(ink.copy(alpha = 0.4f), reach, at, style = Stroke(1.5.dp.toPx()))
    drawCircle(scheme.surface, 10.dp.toPx(), at)
    drawCircle(ink, 7.dp.toPx(), at)
}
