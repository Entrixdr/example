package app.aisle.ui.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.math.roundToInt

/** Recognized text laid out by hand. Letters are half as wide as they are tall. */
class Page(private val width: Int = 1200, private val height: Int = 1000) {
    private val lines = mutableListOf<OcrLine>()

    fun text(text: String, left: Int, top: Int, size: Int) = apply {
        val letter = size / 2.0
        val words = Regex("\\S+").findAll(text).map { m ->
            OcrWord(m.value, OcrBox(left + (m.range.first * letter).toInt(), top, left + ((m.range.last + 1) * letter).toInt(), top + size))
        }.toList()
        lines += OcrLine(text, OcrBox(words.first().box.left, top, words.last().box.right, top + size), words)
    }

    /** A shelf tag about 340 wide and 180 high. */
    fun tag(name: String, price: String, below: String = "", left: Int, top: Int = 100) = apply {
        if (name.isNotEmpty()) text(name, left, top, 26)
        text(price, left, top + 45, 80)
        if (below.isNotEmpty()) text(below, left, top + 145, 24)
    }

    fun frame() = OcrFrame(width, height, lines.toList())
}

/** Three jars that can be compared, the middle one the best value. */
fun jamShelf(dx: Int = 0) = Page()
    .tag("Strawberry Jam 340g", "£1.89", "55.6p per 100g", left = 40 + dx)
    .tag("Raspberry Jam 454g", "£1.60", "35.2p per 100g", left = 440 + dx)
    .tag("Apricot Jam 370g", "£2.20", "59.5p per 100g", left = 840 + dx)
    .frame()

fun OcrFrame.scaled(by: Double): OcrFrame {
    fun Int.scaled() = (this * by).roundToInt()
    fun OcrBox.scaled() = OcrBox(left.scaled(), top.scaled(), right.scaled(), bottom.scaled())
    return OcrFrame(width.scaled(), height.scaled(), lines.map { line ->
        line.copy(box = line.box.scaled(), words = line.words.map { it.copy(box = it.box.scaled()) })
    })
}

/** What the recognizer made of a real photo, from the fixtures of the core module, such as `tags/tag_65793_0`. */
fun realFrame(name: String): OcrFrame {
    val root = Json.parseToJsonElement(File("../core/src/test/resources/ocr/$name.json").readText()).jsonObject
    fun box(e: JsonElement?) = e!!.jsonArray.map { it.jsonPrimitive.int }.let { (l, t, r, b) -> OcrBox(l, t, r, b) }
    fun text(e: JsonElement) = e.jsonObject.getValue("text").jsonPrimitive.content
    return OcrFrame(root.getValue("width").jsonPrimitive.int, root.getValue("height").jsonPrimitive.int, root.getValue("lines").jsonArray.map { line ->
        OcrLine(text(line), box(line.jsonObject["box"]), line.jsonObject.getValue("words").jsonArray.map { OcrWord(text(it), box(it.jsonObject["box"])) })
    })
}
