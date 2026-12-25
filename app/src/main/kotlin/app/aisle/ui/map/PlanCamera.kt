package app.aisle.ui.map

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import app.aisle.core.walk.SectionSpot
import kotlin.math.max

/** The part of the plan that has something on it, in metres. y grows away from the door. */
@Immutable
internal data class PlanBounds(val left: Double, val bottom: Double, val right: Double, val top: Double) {
    companion object {
        fun of(spots: List<SectionSpot>) = PlanBounds(
            spots.minOf { it.xMetres }, spots.minOf { it.yMetres }, spots.maxOf { it.xMetres }, spots.maxOf { it.yMetres },
        )
    }
}

/** Room around the outermost blocks for their names, in pixels. Names keep out of the lowest [door], where the door is drawn. */
internal data class PlanMargins(val side: Float, val top: Float, val bottom: Float, val door: Float = 0f)

/**
 * Which part of the plan is on screen. With [zoom] 1 it is all of it, and it never gets smaller than that, so the plan
 * cannot be lost.
 */
@Stable
internal class PlanCamera(private val bounds: PlanBounds, private val margins: PlanMargins, private val largestScale: Float) {
    var screen by mutableStateOf(IntSize.Zero)
    var zoom by mutableFloatStateOf(1f)
        private set
    private var shift by mutableStateOf(Offset.Zero)

    val isWhole by derivedStateOf { zoom == 1f }

    /** Pixels to a metre when everything is in view. */
    private val fitted: Float
        get() {
            val across = max(1.0, bounds.right - bounds.left).toFloat()
            val up = max(1.0, bounds.top - bounds.bottom).toFloat()
            val room = Size(screen.width - 2 * margins.side, screen.height - margins.top - margins.bottom)
            return minOf(room.width / across, room.height / up, largestScale).coerceAtLeast(1f)
        }

    /** Pixels to a metre. */
    val scale: Float get() = fitted * zoom

    fun toScreen(x: Double, y: Double): Offset {
        val fitted = fitted
        val middle = Offset(screen.width / 2f, (margins.top + screen.height - margins.bottom) / 2)
        val whole = Offset(
            middle.x + ((x - (bounds.left + bounds.right) / 2) * fitted).toFloat(),
            middle.y - ((y - (bounds.bottom + bounds.top) / 2) * fitted).toFloat(),
        )
        return whole * zoom + shift
    }

    /** Everything that can be brought on screen, in metres from the door, down the screen. */
    val reach: Rect
        get() {
            val fitted = fitted
            val x = ((bounds.left + bounds.right) / 2).toFloat()
            val y = -((bounds.bottom + bounds.top) / 2).toFloat()
            val middle = (margins.top + screen.height - margins.bottom) / 2
            return Rect(x - screen.width / 2f / fitted, y - middle / fitted, x + screen.width / 2f / fitted, y + (screen.height - margins.door - middle) / fitted)
        }

    fun pinch(at: Offset, pan: Offset, by: Float) {
        val old = zoom
        zoom = (zoom * by).coerceIn(1f, max(4f, largestScale / fitted))
        moveTo(at - (at - shift) * (zoom / old) + pan)
    }

    private fun moveTo(to: Offset) {
        shift = Offset(
            to.x.coerceIn(screen.width * (1 - zoom), 0f),
            to.y.coerceIn(screen.height * (1 - zoom), 0f),
        )
    }

    suspend fun zoomBy(by: Float) {
        val middle = Offset(screen.width / 2f, screen.height / 2f)
        var done = 1f
        animate(1f, by, animationSpec = tween(MOVE_MILLIS)) { value, _ ->
            pinch(middle, Offset.Zero, value / done)
            done = value
        }
    }

    suspend fun showAll() {
        val fromZoom = zoom
        val from = shift
        animate(1f, 0f, animationSpec = tween(MOVE_MILLIS)) { left, _ ->
            zoom = 1 + (fromZoom - 1) * left
            moveTo(from * left)
        }
    }

    /** Brings a place to the middle, as far as the edges of the plan allow. */
    suspend fun centreOn(x: Double, y: Double) {
        val from = shift
        val by = Offset(screen.width / 2f, screen.height / 2f) - toScreen(x, y)
        animate(0f, 1f, animationSpec = tween(MOVE_MILLIS)) { done, _ -> moveTo(from + by * done) }
    }

    private companion object {
        const val MOVE_MILLIS = 350
    }
}
