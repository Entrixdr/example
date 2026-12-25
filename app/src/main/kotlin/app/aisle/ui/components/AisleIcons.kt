package app.aisle.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Icons the small Material set lacks. The full set would add megabytes for these few. */
object AisleIcons {
    val List by icon(
        "M4 10.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3zM4 4.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3zM4 16.5a1.5 1.5 0 1 0 0 3 " +
            "1.5 1.5 0 0 0 0-3zM8 5h13v2H8zM8 11h13v2H8zM8 17h13v2H8z",
    )
    val Tag by icon(
        "M21.41 11.58l-9-9C12.05 2.22 11.55 2 11 2H4a2 2 0 0 0-2 2v7c0 .55.22 1.05.59 1.42l9 9c.36.36.86.58 1.41.58s1.05-.22 " +
            "1.41-.59l7-7c.37-.36.59-.86.59-1.41s-.23-1.06-.59-1.42zM13 20.01L4 11V4h7l9 9zM6.5 5a1.5 1.5 0 1 0 0 3 " +
            "1.5 1.5 0 0 0 0-3z",
    )
    val Barcode by icon(
        "M3 8V4a1 1 0 0 1 1-1h4v2H5v3zM16 3h4a1 1 0 0 1 1 1v4h-2V5h-3zM3 16h2v3h3v2H4a1 1 0 0 1-1-1zM19 16h2v4a1 1 0 0 1-1 " +
            "1h-4v-2h3zM7 7.5h2v9H7zM10.5 7.5h1v9h-1zM13 7.5h1v9h-1zM15.5 7.5h1.5v9h-1.5z",
    )
    val Map by icon(
        "M20.5 3l-.16.03L15 5.1 9 3 3.36 4.9a.5.5 0 0 0-.36.48V20.5c0 .28.22.5.5.5l.16-.03L9 18.9l6 2.1 5.64-1.9a.5.5 0 0 0 " +
            ".36-.48V3.5a.5.5 0 0 0-.5-.5zM10 5.47l4 1.4v11.66l-4-1.4zM5 6.46l3-1.01v11.7l-3 1.16zM19 17.54l-3 1.01V6.86l3-1.16z",
    )
    val Receipt by icon(
        "M19.5 3.5L18 2l-1.5 1.5L15 2l-1.5 1.5L12 2l-1.5 1.5L9 2 7.5 3.5 6 2 4.5 3.5 3 2v20l1.5-1.5L6 22l1.5-1.5L9 22l1.5-1.5" +
            "L12 22l1.5-1.5L15 22l1.5-1.5L18 22l1.5-1.5L21 22V2zM19 19.09H5V4.91h14zM7 15h10v2H7zM7 11h10v2H7zM7 7h10v2H7z",
    )
    val Torch by icon("M7 2v11h3v9l7-12h-4l4-8z")
    val Minus by icon("M19 13H5v-2h14z")
    val Backspace by icon(
        "M22 3H7c-.69 0-1.23.35-1.59.88L0 12l5.41 8.11c.36.53.9.89 1.59.89h15a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2zM22 19H7.07L2.4 12" +
            "l4.66-7H22zM10.41 17L14 13.41 17.59 17 19 15.59 15.41 12 19 8.41 17.59 7 14 10.59 10.41 7 9 8.41 12.59 12 9 15.59z",
    )
    val Door by icon("M19 19V5a2 2 0 0 0-2-2H7a2 2 0 0 0-2 2v14H3v2h18v-2zM15 13a1 1 0 1 1 0-2 1 1 0 0 1 0 2z")
    val Fit by icon("M3 9V3h6v2H5v4zM15 3h6v6h-2V5h-4zM5 15v4h4v2H3v-6zM19 15h2v6h-6v-2h4z")

    private fun icon(path: String) = lazy {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()
    }
}
