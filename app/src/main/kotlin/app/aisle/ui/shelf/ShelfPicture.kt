package app.aisle.ui.shelf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import app.aisle.ui.theme.AisleTheme
import app.aisle.ui.theme.TagFont
import app.aisle.ui.theme.Tone

/** The marked tags over the live picture. Screen readers get the same from the list. */
@Composable
fun LiveOutlines(outlines: List<Outline>, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    val now by rememberUpdatedState(outlines)
    val measurer = rememberTextMeasurer()
    val best = AisleTheme.colors.bestValue
    Canvas(
        modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) { detectTapGestures { at -> now.under(at)?.let { onChoose(it.mark) } } },
    ) {
        for (outline in outlines) mark(outline, outline.box, measurer, best)
    }
}

/** A still photo with its marks. Two fingers zoom and move it, a double tap zooms in and out with one hand. */
@Composable
fun ZoomablePhoto(image: ImageBitmap, outlines: List<Outline>, onChoose: (String) -> Unit, modifier: Modifier = Modifier) {
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    var corner by remember(image) { mutableStateOf(Offset.Zero) }
    val now by rememberUpdatedState(outlines)
    val measurer = rememberTextMeasurer()
    val best = AisleTheme.colors.bestValue

    fun zoomTo(target: Float, around: Offset, view: IntSize) {
        val next = target.coerceIn(1f, MAX_ZOOM)
        val before = place(image, view, zoom, corner)
        corner = around - (around - before.topLeft) * (next / zoom)
        zoom = next
    }
    Canvas(
        modifier.fillMaxSize().clipToBounds().semantics { contentDescription = "Photo of the shelf" }
            .pointerInput(image) {
                detectTransformGestures { around, pan, by, _ ->
                    zoomTo(zoom * by, around, size)
                    corner = place(image, size, zoom, corner + pan).topLeft
                }
            }
            .pointerInput(image) {
                detectTapGestures(
                    onDoubleTap = { zoomTo(if (zoom > 1f) 1f else DOUBLE_TAP_ZOOM, it, size) },
                    onTap = { at ->
                        val shown = place(image, size, zoom, corner)
                        now.map { it.copy(box = it.box.on(shown, image)) }.under(at)?.let { onChoose(it.mark) }
                    },
                )
            },
    ) {
        val shown = place(image, IntSize(size.width.toInt(), size.height.toInt()), zoom, corner)
        withTransform({
            translate(shown.left, shown.top)
            scale(shown.width / image.width, shown.height / image.height, Offset.Zero)
        }) { drawImage(image) }
        for (outline in outlines) mark(outline, outline.box.on(shown, image), measurer, best)
    }
}

private const val MAX_ZOOM = 6f
private const val DOUBLE_TAP_ZOOM = 2.5f

/** Where the photo is drawn: all of it at zoom 1, and never leaving a gap that it could fill. */
internal fun place(image: ImageBitmap, view: IntSize, zoom: Float, corner: Offset): Rect {
    val fit = minOf(view.width.toFloat() / image.width, view.height.toFloat() / image.height) * zoom
    val size = Size(image.width * fit, image.height * fit)
    fun along(at: Float, length: Float, room: Float) = if (length <= room) (room - length) / 2 else at.coerceIn(room - length, 0f)
    return Rect(Offset(along(corner.x, size.width, view.toSize().width), along(corner.y, size.height, view.toSize().height)), size)
}

private fun Rect.on(shown: Rect, image: ImageBitmap): Rect {
    val by = shown.width / image.width
    return Rect(left * by + shown.left, top * by + shown.top, right * by + shown.left, bottom * by + shown.top)
}

/** The smallest one, because a badly read tag can have a box that covers its neighbours. */
private fun List<Outline>.under(at: Offset): Outline? =
    filter { it.box.inflate(16f).contains(at) }.minByOrNull { it.box.width * it.box.height }

private fun DrawScope.mark(outline: Outline, box: Rect, measurer: TextMeasurer, best: Tone) {
    val frame = box.inflate(4.dp.toPx())
    if (!frame.overlaps(Rect(Offset.Zero, size))) return
    val radius = CornerRadius(6.dp.toPx())
    val line = if (outline.isBest) 4.dp.toPx() else 2.5.dp.toPx()
    // The dark edge keeps the frame visible on white labels.
    drawRoundRect(Color.Black.copy(alpha = 0.55f), frame.topLeft, frame.size, radius, Stroke(line + 3.dp.toPx()))
    drawRoundRect(if (outline.isBest) best.container else Color.White, frame.topLeft, frame.size, radius, Stroke(line))

    val text = measurer.measure(
        if (outline.isBest) "${outline.mark} Best" else outline.mark,
        TextStyle(fontFamily = TagFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = if (outline.isBest) best.content else Color.White),
    )
    val badge = Size(maxOf(text.size.width + 12.dp.toPx(), 26.dp.toPx()), text.size.height + 2.dp.toPx())
    val at = Offset(
        frame.left.coerceIn(0f, maxOf(0f, size.width - badge.width)),
        (frame.top - badge.height).coerceIn(0f, maxOf(0f, size.height - badge.height)),
    )
    drawRoundRect(if (outline.isBest) best.container else Color(0xE6101A15), at, badge, CornerRadius(4.dp.toPx()))
    drawText(text, topLeft = at + Offset((badge.width - text.size.width) / 2, (badge.height - text.size.height) / 2))
}
