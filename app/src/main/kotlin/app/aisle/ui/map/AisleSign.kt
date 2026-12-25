package app.aisle.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aisle.core.map.SeenPlace

/** How far an aisle can be relied on. Each of them looks different from across a room and has its own words. */
internal enum class SignLook(val word: String?) {
    SEEN(null),

    /** Seen there, but it may not be what was asked for. */
    CLOSE(null),
    MAY_HAVE_MOVED("Was in"),
    GUESS("Maybe"),
}

/** Like the sign that hangs over an aisle. Only what was asked for, was seen there and probably still is gets a solid one. */
@Composable
internal fun AisleSign(name: String, look: SignLook, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val ink = when (look) {
        SignLook.SEEN -> scheme.onPrimary
        SignLook.CLOSE, SignLook.MAY_HAVE_MOVED -> scheme.onPrimaryContainer
        SignLook.GUESS -> scheme.onSurfaceVariant
    }
    val board = when (look) {
        SignLook.SEEN -> Modifier.background(scheme.primary, MaterialTheme.shapes.small)
        SignLook.CLOSE, SignLook.MAY_HAVE_MOVED -> Modifier.background(scheme.primaryContainer, MaterialTheme.shapes.small)
        SignLook.GUESS -> Modifier.drawBehind {
            val width = 2.dp.toPx()
            drawRoundRect(
                scheme.outline, Offset(width / 2, width / 2), Size(size.width - width, size.height - width), CornerRadius(6.dp.toPx()),
                Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
            )
        }
    }
    Column(modifier.then(board).heightIn(min = 44.dp).padding(horizontal = 10.dp, vertical = 6.dp), Arrangement.Center) {
        if (look.word != null) Text(look.word, color = ink, style = MaterialTheme.typography.bodySmall)
        Text(name, color = ink, style = MaterialTheme.typography.titleLarge.copy(fontSize = sizeFor(name).sp, lineHeight = (sizeFor(name) + 3).sp))
    }
}

/** "Confectionery" would not fit on a sign in letters as large as those of "Aisle 3". */
private fun sizeFor(name: String): Float = (LARGEST * MOST_LETTERS / name.split(' ').maxOf { it.length }).coerceIn(SMALLEST, LARGEST)

private const val LARGEST = 24f
private const val SMALLEST = 15f
private const val MOST_LETTERS = 8

/** The sign for a place. In words when nobody said which aisle it is. */
@Composable
internal fun AisleSign(place: SeenPlace, isOnlyClose: Boolean, modifier: Modifier = Modifier) {
    val aisle = place.aisle ?: return Text(NO_AISLE, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AisleSign(aisle.name, if (place.mayHaveMoved) SignLook.MAY_HAVE_MOVED else if (isOnlyClose) SignLook.CLOSE else SignLook.SEEN, modifier)
}

internal const val NO_AISLE = "No aisle given"
