package app.aisle.core.shelf

import app.aisle.core.SizeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal class NameReading(val text: String, val words: List<Word>, val size: SizeReading? = null)

/** Picks the product name out of a tag: the block of ordinary words closest above or beside the price. */
internal class TagNames(private val page: TagPage) {
    private class Line(val words: List<Word>) {
        val place: Place = words.map { it.place }.reduce(Place::plus)
        val height: Double = words.map { it.place.height }.median()
        val letters: Int = words.sumOf { it.letters }
    }

    /** Whether the [phrase] could be the first line of a name. */
    fun isName(phrase: Phrase) = phrase.words.sumOf { it.letters } >= 6 && lineOf(phrase.words, emptySet()) != null

    fun read(region: Region, taken: Set<Word>, sizes: List<SizeReading> = emptyList(), units: List<UnitReading> = emptyList()): NameReading {
        val h = region.anchor.height
        val price = region.anchor.place
        val inSizes = sizes.flatMap { it.words }.toSet()
        val smallPrint = sizes.map { it.place } + units.map { it.place }
        val lines = page.band(region.top, region.bottom).lines.mapNotNull { line -> lineOf(line.filter { it !in taken && region.holds(it.place) }, inSizes) }
            .filter { it.height < h * 0.8 && it.place.centerY < price.centerY + h * 0.35 && price.top - it.place.bottom < h * MAX_DISTANCE }
        val found = blocks(lines).filter { b -> b.sumOf { it.letters } >= 6 && b.sumOf { it.words.size } >= 2 || b.sumOf { it.letters } >= 8 }
        val block = found.filter { b -> b.minOf { max(it.place.left - price.right, price.left - it.place.right) } < h * MAX_ASIDE }
            .ifEmpty { found.filter { it.last().place.left < price.left && isOver(smallPrint, it, h) } }
            .minByOrNull { b -> max(0.0, price.top - b.maxOf { it.place.bottom }) / h - min(40, b.sumOf { it.letters }) / 40.0 }
            ?.takeIf { b -> price.top - b.maxOf { it.place.bottom } < h * 0.9 || hasPrintBetween(region, b, inSizes) }
            ?: return NameReading("", emptyList())
        return readings.getOrPut(block) { reading(block) }
    }

    /** A name far to the left of the price is on the same tag as the [smallPrint] that begins right below it. */
    private fun isOver(smallPrint: List<Place>, block: List<Line>, h: Double) = smallPrint.any { p ->
        abs(p.left - block.last().place.left) < h * 0.5 && p.top - block.last().place.bottom in -h * 0.3..h * 1.5
    }

    /** The same lines come up for every way to split a row, so each is read once. */
    private val nameLines = HashMap<List<Word>, Line?>()
    private val readings = HashMap<List<Line>, NameReading>()

    private fun lineOf(words: List<Word>, inSizes: Set<Word>): Line? {
        if (words.isEmpty()) return null
        if (inSizes.containsAll(words) && words.sumOf { it.letters } < 8) return null
        // Only a number at the end depends on what the region holds.
        if (words.last().letters == 0 && words.last() in inSizes) return nameLine(words, inSizes)
        if (words !in nameLines) nameLines[words] = nameLine(words, emptySet())
        return nameLines[words]
    }

    private fun reading(block: List<Line>): NameReading {
        val words = block.flatMap { it.words }
        val raw = words.joinToString(" ") { it.text }
        val size = SizeParser.parse(raw)
        return NameReading(withoutSize(raw), words, size?.let { SizeReading(it, null, emptyList(), words) })
    }

    /**
     * Words well above a price are the tag's only if other small print (codes, sizes, dates) ties the two together.
     * An empty band below them means that they are on the product above the shelf.
     */
    private fun hasPrintBetween(region: Region, block: List<Line>, inSizes: Set<Word>): Boolean {
        val h = region.anchor.height
        val price = region.anchor.place
        val name = block.flatMap { it.words }.toSet()
        val height = block.maxOf { it.height }
        val bottom = block.maxOf { it.place.bottom }
        return page.band(region.top, region.bottom).lines.any { line ->
            line.any { w ->
                (w.digits >= 2 || w.digits == 1 && w in inSizes) && w.place.top - bottom < h * 0.9 && w.place.height < min(height * 1.6, h * 0.6) && region.holds(w.place) &&
                    w.place.centerY in block.first().place.top - h * 1.5..price.bottom + h && w !in name
            }
        }
    }

    private fun nameLine(words: List<Word>, inSizes: Set<Word>): Line? {
        val text = words.joinToString(" ") { it.upper }
        if (notAName.containsMatchIn(text)) return null
        val countsPieces = words.first().letters == 0 && SizeParser.parse(words.take(2).joinToString(" ") { it.text })?.unit == SizeUnit.COUNT
        val kept = words.dropWhile { it.letters == 0 && !countsPieces }.dropLastWhile { it.letters == 0 && it !in inSizes }
        val letters = kept.sumOf { it.letters }
        val digits = words.sumOf { it.digits }
        if (letters < 4 || kept.none { it.letters >= 3 } || letters < 2 * digits) return null
        return Line(kept)
    }

    private fun blocks(lines: List<Line>): List<List<Line>> {
        val out = mutableListOf<MutableList<Line>>()
        for (line in lines.sortedBy { it.place.centerY }) {
            val block = out.firstOrNull { b ->
                val last = b.last()
                val size = max(last.height, line.height)
                line.place.top - last.place.bottom in -size * 0.8..size * LEADING && line.place.overlapX(last.place) > 0 &&
                    size < 2 * min(last.height, line.height)
            }
            if (block != null) block += line else out += mutableListOf(line)
        }
        return out
    }

    companion object {
        private const val MAX_DISTANCE = 2.6

        /** Lines of one name stand closer than this; the shop's own name in a band above it does not. */
        private const val LEADING = 0.5
        private const val MAX_ASIDE = 1.2
        private val trailingSize = Regex("\\s*(?:\\d+\\s*[xX×]\\s*)?\\d*[.,]?\\d+\\s*(?:FL\\.? ?OZ|OZ|0Z|KG|G|GM|LBS?|ML|CL|L|CT|COUNT|PK|PACK)\\.?$", RegexOption.IGNORE_CASE)
        private val trailingCount = Regex("(?:\\s+\\S{1,2})?\\s*(?<![A-Za-z])[xX×]\\s*$")
        private val spaces = Regex("\\s+")
        private val notAName = Regex(
            "UN[A-Z]T\\s*PR|PRICE\\b|\\bONLY\\b|\\bSALE\\b|\\bSAVE|\\bMEMBER|\\bREG(ULAR)?\\b|EVERYDAY|CLEAN LA|GLUTEN FR|KETO FR|" +
                "PLANT BASED|FREE FROM|NON.?GMO|\\bNET ?WT|\\bWT\\b|\\bVALID\\b|\\bTHRU\\b|PARTICIPATING|POINTS|\\bAISLE\\b|\\bSHELF\\b|" +
                "CLUBCARD|LIDL PLUS|WITH (?:YOUR |A )?CARD|\\bWAS\\b|\\bNOW ?[£$€\\d]|\\bFOR [£$€]?\\d|\\bPER\\b|\\bPER[O0]|QUANTIT|SUPPLIES|" +
                "\\bBUY (?:ONE|TWO|\\d)\\b|\\bBOGOF\\b|\\d[P¢]? EACH\\b",
        )

        /** [name] without the size at its end. */
        fun withoutSize(name: String): String =
            name.replace(trailingSize, "").replace(trailingCount, "").trim(' ', '-', ',', '.', ':', ';', '\'', '"', '*').replace(spaces, " ")
    }
}
