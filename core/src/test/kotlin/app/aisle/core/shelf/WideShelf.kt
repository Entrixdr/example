package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.MultiBuy
import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** What one label says. [name] is as it was recognized, [size] and [unitPrice] are null when they are not on it. */
internal class WideLabel(
    val name: String, val cents: Long, val size: PackSize?, val unitPrice: UnitPrice?, val offer: MultiBuy?, val card: Long?,
    val price: OcrBox,
    /** False when the recognizer did not see the price at all. */
    val hasPrice: Boolean,
    /** Where the offer or the card price is printed. */
    val strip: OcrBox?,
)

/**
 * A made-up stretch of shelf with one to three labels side by side and one to three above each other, as many shops print them:
 * name along the top, size and unit price in small print under it on the left, the price large on the far right, and sometimes a
 * strip with an offer or a card price under all of it. The same [seed] gives the same picture. Lengths are in heights of the price.
 */
internal class WideShelf(seed: Long) {
    private class Print(val text: String, val x: Double, val y: Double, val height: Double) {
        val right get() = x + text.length * height * LETTER
    }

    private class Drawn(
        val product: ListedProduct, val cents: Long, val offer: MultiBuy?, val card: Long?,
        val name: List<Print>, val size: Print?, val unit: Print?, val price: Print, val strip: Print?,
    )

    private val random = Random(seed)
    private val columns = 1 + random.nextInt(3)
    private val rows = 1 + random.nextInt(3)
    private val width = between(3.0, 12.0)
    private val gap = if (random.nextInt(4) == 0) 0.0 else between(0.0, width / 2)
    val labels: List<WideLabel>
    val frame: OcrFrame

    // One kind of label on one shelf.
    private val margin = between(0.2, 0.5)
    private val nameHeight = between(0.35, 0.55)
    private val smallPrint = between(0.3, 0.45).coerceAtMost((width - 2 * margin) / 14 / LETTER)
    private val stripHeight = between(0.5, 0.75)
    private val stripSide = random.nextInt(3)
    private val nameLines = 1 + random.nextInt(2)
    private val misread = between(0.02, 0.05)

    init {
        val catalogue = Catalogue.products.shuffled(random).iterator()
        val drawn = List(rows) { List(columns) { draw(catalogue.next()) } }
        val height = drawn.flatten().maxOf { bottom(it) }
        val rowGap = height * between(0.1, 1.0)
        val (frameWidth, frameHeight) = listOf(1440 to 1920, 1440 to 1920, 1920 to 1440, 3024 to 4032)[random.nextInt(4)]
        val wide = columns * width + (columns - 1) * gap
        val high = rows * height + (rows - 1) * rowGap
        val scale = minOf(frameWidth * 0.94 / (wide + 1), frameHeight * 0.88 / (high + 1), 160.0) * between(0.6, 1.0)
        val turn = Math.toRadians(between(-3.0, 3.0))
        val middleX = frameWidth / 2 + between(-1.0, 1.0) * (frameWidth * 0.94 - wide * scale) / 2
        val middleY = frameHeight / 2 + between(-1.0, 1.0) * (frameHeight * 0.88 - high * scale) / 2
        fun box(left: Double, top: Double, right: Double, bottom: Double): OcrBox {
            val corners = listOf(left to top, right to top, right to bottom, left to bottom).map { (x, y) ->
                val (u, v) = (x - wide / 2) * scale to (y - high / 2) * scale
                middleX + u * cos(turn) - v * sin(turn) to middleY + u * sin(turn) + v * cos(turn)
            }
            fun jitter() = random.nextInt(3) - 1
            return OcrBox(
                corners.minOf { it.first }.roundToInt() + jitter(), corners.minOf { it.second }.roundToInt() + jitter(),
                corners.maxOf { it.first }.roundToInt() + jitter(), corners.maxOf { it.second }.roundToInt() + jitter(),
            )
        }
        val lines = mutableListOf<OcrLine>()
        fun print(print: Print, x: Double, y: Double): String {
            val words = Regex("\\S+").findAll(print.text).map { m ->
                val from = x + print.x + m.range.first * print.height * LETTER
                OcrWord(misread(m.value), box(from, y + print.y, from + m.value.length * print.height * LETTER, y + print.y + print.height))
            }.toList()
            val line = OcrLine(words.joinToString(" ") { it.text }, words.map { it.box }.reduce(OcrBox::plus), words)
            // The recognizer runs neighbouring labels together where little is between them.
            val before = lines.lastOrNull { it.box.right in line.box.left - line.box.height..line.box.left && abs(it.box.centerY - line.box.centerY) < line.box.height / 4 }
            if (before != null && random.nextInt(3) == 0) {
                lines -= before
                lines += OcrLine(before.text + " " + line.text, before.box + line.box, before.words + words)
            } else lines += line
            return line.text
        }
        labels = drawn.flatMapIndexed { row, labels ->
            labels.mapIndexed { column, label ->
                val x = column * (width + gap)
                val y = row * (height + rowGap)
                val name = label.name.joinToString(" ") { print(it, x, y) }
                label.size?.let { print(it, x, y) }
                label.unit?.let { print(it, x, y) }
                val hasPrice = random.nextInt(30) != 0
                if (hasPrice) print(label.price, x, y)
                label.strip?.let { print(it, x, y) }
                fun boxOf(print: Print) = box(x + print.x, y + print.y, x + print.right, y + print.y + print.height)
                val size = label.product.size!!
                WideLabel(
                    name, label.cents, size.takeIf { label.size != null }, perHundred(size, label.cents).takeIf { label.unit != null },
                    label.offer, label.card, boxOf(label.price), hasPrice, label.strip?.let(::boxOf),
                )
            }
        }
        frame = OcrFrame(frameWidth, frameHeight, lines)
    }

    private fun between(from: Double, to: Double) = from + random.nextDouble() * (to - from)

    private fun money(cents: Long) = if (cents < 100 && random.nextBoolean()) "${cents}p" else "£%d.%02d".format(cents / 100, cents % 100)

    private fun perHundred(size: PackSize, cents: Long): UnitPrice {
        val base = when (size.dimension) {
            Dimension.WEIGHT -> UnitPrice(0.0, SizeUnit.G, 100.0)
            Dimension.VOLUME -> UnitPrice(0.0, SizeUnit.ML, 100.0)
            Dimension.COUNT -> UnitPrice(0.0, SizeUnit.COUNT)
        }
        return base.copy(cents = cents / size.baseAmount * base.per)
    }

    private fun draw(product: ListedProduct): Drawn {
        val cents = if (random.nextInt(8) == 0) 40L + random.nextInt(59) else 100L + 5 * random.nextInt(140)
        val size = product.size!!
        val per = perHundred(size, cents)
        val perText = (if (per.cents < 100) "%.1fp".format(per.cents) else "£%.2f".format(per.cents / 100)) +
            when (size.dimension) { Dimension.COUNT -> " each"; Dimension.WEIGHT -> " per 100g"; else -> " per 100ml" }
        val price = money(cents)
        val room = width - 2 * margin
        // Names are cut where the label ends, or go on in a second line.
        var words = (product.name + listOf("", "", " in a Rich Sauce", " Family Pack Extra Value")[random.nextInt(4)]).split(' ')
        val names = mutableListOf<Print>()
        while (words.isNotEmpty() && names.size < nameLines) {
            val fitting = words.indices.lastOrNull { words.take(it + 1).joinToString(" ").length * nameHeight * LETTER <= room } ?: break
            names += Print(words.take(fitting + 1).joinToString(" "), margin, margin + names.size * nameHeight * 1.2, nameHeight)
            words = words.drop(fitting + 1)
        }
        val under = names.lastOrNull()?.let { it.y + it.height } ?: margin
        val sizePrint = Print(sizeText(size), margin, under + between(0.1, 0.35), smallPrint * 1.1).takeIf { random.nextInt(8) != 0 }
        val unitPrint = Print(perText, margin, (sizePrint?.let { it.y + it.height } ?: under) + between(0.1, 0.6), smallPrint).takeIf { random.nextInt(5) != 0 }
        val left = listOfNotNull(sizePrint, unitPrint)
        val at = width - margin - price.length * LETTER
        val fits = left.none { it.right + 0.3 > at }
        val bottom = left.maxOfOrNull { it.y + it.height } ?: under
        val pricePrint = Print(price, at, if (fits) maxOf(under + 0.1, bottom - 1 + between(-0.3, 0.2)) else bottom + between(0.1, 0.3), 1.0)
        val below = maxOf(bottom, pricePrint.y + 1) + between(0.15, 0.5)
        var offer: MultiBuy? = null
        var card: Long? = null
        val strip = when (random.nextInt(5)) {
            0, 1 -> {
                val quantity = 2 + random.nextInt(2)
                val total = (cents * quantity * between(0.7, 0.9) / 50).roundToInt() * 50L
                val isCount = quantity == 3 && random.nextInt(4) == 0
                offer = MultiBuy(quantity, if (isCount) 2 * cents else total)
                (if (random.nextInt(4) == 0) "Any " else "") + "$quantity for " + when {
                    isCount -> "2"
                    total % 100 == 0L && random.nextBoolean() -> "£${total / 100}"
                    else -> "£%d.%02d".format(total / 100, total % 100)
                }
            }
            2 -> {
                card = cents * 4 / 5
                if (random.nextBoolean()) "£%d.%02d Clubcard Price".format(card / 100, card % 100) else "Clubcard Price £%d.%02d".format(card / 100, card % 100)
            }
            else -> null
        }
        val stripPrint = strip?.let {
            val height = stripHeight.coerceAtMost(room / it.length / LETTER)
            val spare = room - it.length * height * LETTER
            Print(it, margin + spare * stripSide / 2, below, height)
        }
        return Drawn(product, cents, offer, card, names, sizePrint, unitPrint, pricePrint, stripPrint)
    }

    private fun bottom(label: Drawn) = (listOfNotNull(label.size, label.unit, label.price, label.strip) + label.name).maxOf { it.y + it.height } + margin

    private fun sizeText(size: PackSize): String = (if (size.packs > 1) "${size.packs} x " else "") + size.amount.toString().removeSuffix(".0") + when (size.unit) {
        SizeUnit.COUNT -> " pack"
        else -> size.unit.label
    }

    /** Letters and pound signs only: a wrong digit makes a wrong price that nobody could tell. */
    private fun misread(word: String) = word.map { c -> if (!c.isDigit() && c != '.' && random.nextDouble() < misread) likeness[c] ?: "x" else c }.joinToString("")

    private companion object {
        /** Width of a letter for its height. */
        const val LETTER = 0.5
        val likeness = mapOf(
            'a' to 'o', 'e' to 'c', 'i' to 'l', 'l' to '1', 'o' to '0', 's' to '5', 'g' to '9', 'm' to 'n', 't' to 'f', 'B' to '8', 'C' to 'G',
            '£' to 'E', 'r' to 'n', 'h' to 'n', 'p' to 'D',
        )
    }
}
