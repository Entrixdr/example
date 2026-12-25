package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where things are printed on one kind of label, in its own pixels. A price that is [flushRight] ends at [priceX]. */
internal class LabelStyle(
    val name: String, val width: Int, val height: Int,
    val priceX: Int, val priceY: Int, val digits: Int, val flushRight: Boolean,
    val perX: Int, val perY: Int, val barcode: OcrBox, val nameIsReadable: Double,
)

internal val labelStyles = listOf(
    LabelStyle("electronic", 320, 160, 24, 42, 64, false, 24, 114, OcrBox(180, 116, 304, 140), 0.3),
    LabelStyle("barcode below", 220, 170, 12, 40, 60, false, 12, 150, OcrBox(12, 112, 150, 142), 0.5),
    LabelStyle("barcode left", 360, 150, 350, 48, 70, true, 10, 60, OcrBox(10, 90, 140, 120), 0.6),
    LabelStyle("barcode right", 360, 150, 10, 46, 64, false, 10, 122, OcrBox(240, 60, 350, 100), 0.6),
    LabelStyle("barcode above", 300, 190, 10, 84, 70, false, 10, 164, OcrBox(10, 36, 140, 64), 0.6),
    LabelStyle("barcode above right", 300, 170, 10, 68, 70, false, 10, 146, OcrBox(186, 32, 292, 58), 0.6),
)

/** One label as it hangs on the shelf. [digits] is null when it has no barcode. */
internal class HungLabel(val style: LabelStyle, val x: Double, val y: Double, val cents: Long, val product: ListedProduct, val digits: String?) {
    val price = if (cents < 100) "${cents}p" else "£%d.%02d".format(cents / 100, cents % 100)
}

/** What one picture shows. [prices] has the box of every price that is in it, read or not. */
internal class Snapshot(val text: OcrFrame, val barcodes: List<SeenBarcode>, val prices: Map<HungLabel, OcrBox>) {
    /** The label with the price that [tag] states, or else the one it was read from. */
    fun labelOf(tag: ShelfTag): HungLabel? {
        val price = tag.print!!.price
        fun OcrBox.holdsMiddleOf(o: OcrBox) = o.centerX in left..right && o.centerY in top..bottom
        return prices.entries.filter { (label, box) -> label.cents == tag.priceCents && tag.box.holdsMiddleOf(box) }
            .minByOrNull { (_, box) -> abs(box.centerX - price.centerX) + abs(box.centerY - price.centerY) }?.key
            ?: prices.entries.firstOrNull { (_, box) -> box.holdsMiddleOf(price) }?.key
    }

    fun hasBarcodeOf(label: HungLabel) = label.digits != null && barcodes.any { it.digits == label.digits }
}

/** A made-up stretch of shelf with 2 to 12 labels, and packs with barcodes of their own. The same [seed] gives the same shelf. */
internal class LabelShelf(seed: Long, tilt: Double? = null) {
    private class Pack(val digits: String, val box: DoubleArray, val words: List<String>)

    private val random = Random(seed)
    val labels = mutableListOf<HungLabel>()
    private val packs = mutableListOf<Pack>()
    private val turn = Math.toRadians(tilt ?: (random.nextDouble() * 40 - 20))
    private val scale = 0.6 + random.nextDouble() * 0.9
    val pitch: Double
    val products = mutableMapOf<String, ListedProduct>()

    init {
        val main = labelStyles[random.nextInt(labelStyles.size)]
        val others = if (random.nextInt(3) == 0) labelStyles[random.nextInt(labelStyles.size)] else main
        val count = 2 + random.nextInt(11)
        val rows = if (count < 4) 1 + random.nextInt(count) else 1 + random.nextInt(3)
        val columns = (count + rows - 1) / rows
        val gap = if (random.nextBoolean()) random.nextInt(14) else 20 + random.nextInt(140)
        val isRail = random.nextInt(3) == 0
        val rowGap = if (isRail) 6 + random.nextInt(40) else 260 + random.nextInt(300)
        val catalogue = Catalogue.products.shuffled(random)
        val alikePrices = random.nextInt(3) == 0
        pitch = (main.width + gap) * scale
        var y = 0.0
        for (row in 0 until rows) {
            var x = random.nextInt(60).toDouble()
            for (column in 0 until columns) {
                val i = labels.size
                if (i >= count) break
                val style = if (random.nextInt(5) == 0) others else main
                val cents = when (random.nextInt(10)) {
                    0 -> 35L + random.nextInt(64)
                    1 -> 1000L + random.nextInt(1500)
                    else -> if (alikePrices) 100L + 50 * random.nextInt(3) else 100L + random.nextInt(800)
                }
                val digits = if (random.nextInt(4) == 0) null else "own$i"
                labels += HungLabel(style, x, y, cents, catalogue[i], digits)
                digits?.let { products[it] = catalogue[i] }
                if (!isRail && random.nextInt(5) < 3) packs += pack("above$i", catalogue[20 + i], x, y, style, isAbove = true)
                if (!isRail && random.nextInt(6) == 0) packs += pack("below$i", catalogue[33 + i], x, y, style, isAbove = false)
                x += style.width + gap
            }
            y += main.height + rowGap
        }
    }

    private fun pack(digits: String, product: ListedProduct, x: Double, y: Double, style: LabelStyle, isAbove: Boolean): Pack {
        val width = 100 + random.nextInt(70)
        val height = 36 + random.nextInt(70)
        val left = x + random.nextInt(style.width) - width / 2
        val bottom = if (isAbove) y - 4 - random.nextInt(110) else y + style.height + 30 + height + random.nextInt(130)
        products[digits] = product
        return Pack(digits, doubleArrayOf(left, bottom - height, left + width, bottom), if (random.nextInt(3) == 0) product.name.uppercase().split(' ').take(3) else emptyList())
    }

    /**
     * [dx] and [dy] are where the camera points. What is not whole inside the frame is not read, and some of the rest is missed or
     * misread. [shift] moves the barcodes against the text.
     */
    fun snap(random: Random, dx: Double = 0.0, dy: Double = 0.0, missed: Double = 0.12, shift: Double = 0.0): Snapshot {
        val width = 1920
        val height = 1440
        val middleX = labels.map { it.x + it.style.width / 2 }.average()
        val middleY = labels.map { it.y + it.style.height / 2 }.average()
        fun box(left: Double, top: Double, right: Double, bottom: Double, moved: Double = 0.0): OcrBox {
            val corners = listOf(left to top, right to top, right to bottom, left to bottom).map { (x, y) ->
                val (u, v) = (x - middleX) * scale + moved to (y - middleY) * scale
                width / 2 - dx + u * cos(turn) - v * sin(turn) to height / 2 - dy + u * sin(turn) + v * cos(turn)
            }
            fun jitter() = random.nextInt(3) - 1
            return OcrBox(
                corners.minOf { it.first }.roundToInt() + jitter(), corners.minOf { it.second }.roundToInt() + jitter(),
                corners.maxOf { it.first }.roundToInt() + jitter(), corners.maxOf { it.second }.roundToInt() + jitter(),
            )
        }
        fun isWhole(b: OcrBox) = b.left >= 0 && b.top >= 0 && b.right <= width && b.bottom <= height
        val lines = mutableListOf<OcrLine>()
        fun text(text: String, x: Double, y: Double, size: Int) {
            val letter = size * 0.52
            val words = Regex("\\S+").findAll(text).map { m ->
                OcrWord(m.value, box(x + m.range.first * letter, y, x + (m.range.last + 1) * letter, y + size))
            }.filter { isWhole(it.box) }.toList()
            if (words.isNotEmpty()) lines += OcrLine(words.joinToString(" ") { it.text }, words.map { it.box }.reduce(OcrBox::plus), words)
        }
        val barcodes = mutableListOf<SeenBarcode>()
        fun barcode(digits: String, b: OcrBox) { if (isWhole(b) && random.nextInt(8) != 0) barcodes += SeenBarcode(digits, b) }
        val prices = mutableMapOf<HungLabel, OcrBox>()
        for (label in labels) {
            val style = label.style
            val priceWidth = label.price.length * 0.52 * style.digits
            val priceX = label.x + if (style.flushRight) style.priceX - priceWidth else style.priceX.toDouble()
            prices[label] = box(priceX, label.y + style.priceY, priceX + priceWidth, label.y + style.priceY + style.digits)
            if (random.nextDouble() >= missed) text(label.price, priceX, label.y + style.priceY, style.digits)
            if (random.nextDouble() < style.nameIsReadable) text(misread(label.product.name.uppercase(), random).take(((style.width - 34) / (17 * 0.52)).toInt()).trim(), label.x + style.priceX.coerceAtMost(24), label.y + 8, 17)
            if (random.nextDouble() < 0.5) text("%.1fp per 100g".format(10 + label.cents / 7.0), label.x + style.perX, label.y + style.perY, 13)
            if (label.digits != null) {
                val b = style.barcode
                barcode(label.digits, box(label.x + b.left, label.y + b.top, label.x + b.right, label.y + b.bottom, shift))
            }
        }
        for (pack in packs) {
            val (left, top, right, bottom) = pack.box
            barcode(pack.digits, box(left, top, right, bottom, shift))
            if (pack.words.isNotEmpty()) text(pack.words.joinToString(" "), left, top - 34, 26)
        }
        return Snapshot(OcrFrame(width, height, lines), barcodes, prices)
    }

    private fun misread(name: String, random: Random): String = when (random.nextInt(4)) {
        0 -> name.map { if (random.nextInt(9) == 0) "XVIRB"[random.nextInt(5)] else it }.joinToString("")
        1 -> name.split(' ').let { it.take(1 + random.nextInt(it.size)) }.joinToString(" ")
        else -> name
    }
}

private operator fun DoubleArray.component4() = this[3]

/** Products of invented and well-known brands, several flavours of some. */
internal object Catalogue {
    private val lines = """
        Heinz Tomato Soup|400 g;Heinz Tomato Ketchup|460 g;Heinz Baked Beans|415 g;Heinz Cream of Chicken Soup|400 g
        Tayto Cheese & Onion Crisps|6 x 25 g;Tayto Salt & Vinegar Crisps|6 x 25 g;Tayto Smoky Bacon Crisps|150 g
        Avonmore Fresh Custard|500 g;Avonmore Fresh Milk|2 l;Avonmore Double Cream|250 ml;Elmlea Double Cream|270 ml
        Hartley's Raspberry Jam|340 g;Hartley's Strawberry Jam|340 g;Hartley's Apricot Jam|340 g;Bonne Maman Raspberry Jam|370 g
        Muller Light Vanilla Yogurt|160 g;Muller Light Strawberry Yogurt|160 g;Muller Corner Peach|136 g;Activia Prune Yogurt|4 x 115 g
        McVitie's Digestive Biscuits|400 g;McVitie's Milk Chocolate Digestives|266 g;McVitie's Hobnobs|255 g;Jacob's Cream Crackers|300 g
        Barry's Gold Blend Tea|80 bags;Lyons Original Tea|80 bags;Nescafe Gold Blend Coffee|200 g;Kenco Smooth Coffee|100 g
        Kellogg's Corn Flakes|500 g;Kellogg's Special K|440 g;Kellogg's Rice Krispies|510 g;Weetabix|24 pack
        Alpro Oat Unsweetened|1 l;Alpro Soya Unsweetened|1 l;Alpro Almond Original|1 l;Oatly Barista Edition|1 l
        Lurpak Slightly Salted Butter|400 g;Lurpak Unsalted Butter|250 g;Kerrygold Pure Irish Butter|227 g;Flora Original Spread|450 g
        Coca-Cola Zero Sugar|6 x 330 ml;Coca-Cola Original Taste|1.5 l;Fanta Orange|2 l;Robinsons Orange Squash|1 l
        Dolmio Bolognese Sauce|500 g;Dolmio Lasagne Sauce|470 g;Loyd Grossman Tikka Masala Sauce|350 g;Patak's Korma Sauce|450 g
        Uncle Ben's Basmati Rice|250 g;Tilda Pure Basmati Rice|1 kg;Napolina Penne Pasta|500 g;Barilla Spaghetti|500 g
        John West Tuna Chunks|4 x 145 g;Princes Mackerel Fillets|125 g;Birds Eye Fish Fingers|280 g;Goodfella's Pepperoni Pizza|330 g
    """
    val products: List<ListedProduct> = lines.trim().lines().flatMap { it.trim().split(';') }.map { entry ->
        entry.split('|').let { (name, size) -> ListedProduct(name, checkNotNull(SizeParser.parse(size)) { size }) }
    }
}
