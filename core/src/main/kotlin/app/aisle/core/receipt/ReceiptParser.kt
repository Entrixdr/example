package app.aisle.core.receipt

import app.aisle.core.OcrFrame
import app.aisle.core.OcrWord
import kotlin.math.abs

object ReceiptParser {
    /**
     * Reads one upright photo of a receipt. Null when there are fewer than two priced lines and no total.
     *
     * A row is left out when its price or name could not be read with confidence, so [Receipt.addsUp] is the
     * caller's sign that something is missing. A weighed item keeps its weight at the end of its name. An offer
     * earned by several items ("Meal Deal") is a line of its own with a negative total.
     */
    fun parse(frame: OcrFrame): Receipt? {
        val receipt = ReceiptReader(ReceiptLayout(frame).rows).read()
        return receipt.takeIf { it.lines.size >= 2 || it.totalCents != null || it.subtotalCents != null }
    }

    /**
     * Joins overlapping photos of one receipt, ordered top to bottom. Lines two neighbouring photos share are kept
     * once. A line the two photos disagree about is left out unless the printed subtotal settles it.
     */
    fun merge(parts: List<Receipt>): Receipt = mergeParts(parts)
}

private class Item(val name: String, val code: String?, val gross: Long, var doubtful: Boolean) {
    var quantity = 1
    var weight: String? = null
    var withheld = false
    val discounts = mutableListOf<Discount>()

    fun line(takeSavings: Boolean): ReceiptLine {
        val off = discounts.filter { takeSavings || !it.savingsNote }.sumOf { it.cents }
        return ReceiptLine(listOfNotNull(name, weight).joinToString(" "), quantity, gross - off)
    }
}

private class Discount(val cents: Long, val savingsNote: Boolean)

private sealed interface Entry {
    class Sold(val item: Item) : Entry
    /** A name whose price was not read. */
    class Unpriced(val name: String, val code: String?) : Entry
    class SharedOffer(val item: Item) : Entry
    class Quantity(val row: QuantityRow) : Entry
    object RegularPrice : Entry
    /** [cents] is null when the amount was not read. */
    class Off(val label: String, val cents: Long?, val code: String?, val savingsNote: Boolean) : Entry
}

private class ReceiptReader(private val rows: List<PrintedRow>) {
    private val pricesHaveSigns = rows.mapNotNull { it.price }.filter { it.cents != null }.let { prices ->
        prices.count { it.hasCurrencySign } >= 0.6 * prices.size
    }
    private val nameLeft = median(rows.filter { it.price != null }.mapNotNull { row ->
        row.words.firstOrNull { it.text.length > 1 }?.box?.left?.toDouble()
    }) ?: 0.0
    private val hasCodes = rows.filter { it.price != null && it.words.isNotEmpty() }.let { priced ->
        val coded = priced.count { row -> CODE.matches(withoutFlags(row.words, true).firstOrNull()?.text ?: "") }
        coded >= 2 && coded >= 0.4 * priced.size
    }

    private val entries = mutableListOf<Entry>()

    fun read(): Receipt {
        val end = readItems()
        val summary = Summary(rows.drop(end))
        settleQuantities()
        settleDiscounts()
        val items = entries.mapNotNull { (it as? Entry.Sold)?.item ?: (it as? Entry.SharedOffer)?.item }.filter { !it.withheld }
        val candidates = sequence {
            for (kept in listOf(items, items.filter { !it.doubtful })) {
                for (takeSavings in listOf(true, false)) yield(kept.map { it.line(takeSavings) })
            }
        }
        val lines = candidates.firstOrNull { c -> summary.confirms(c.sumOf { it.totalCents }) }
            ?: items.filter { !it.doubtful }.map { it.line(takeSavings = true) }
        return summary.receipt(lines)
    }

    /** Fills [entries] and returns the index of the first row that belongs to the totals. */
    private fun readItems(): Int {
        var runningCents = 0L
        var discountCents = 0L
        for ((index, row) in rows.withIndex()) {
            val price = row.price
            val cents = price?.cents
            val kind = kindOf(row.text)
            when (kind) {
                RowKind.SUBTOTAL, RowKind.TAX, RowKind.TOTAL_TAX, RowKind.TOTAL ->
                    if (price != null || runningCents > 0) return index
                RowKind.TENDER ->
                    if (cents != null && runningCents > 0 && (cents >= runningCents || cents == 0L)) return index
                RowKind.HEADING_OR_COUNT -> continue
                RowKind.REGULAR_PRICE -> {
                    entries += Entry.RegularPrice
                    continue
                }
                RowKind.DISCOUNT, RowKind.OTHER -> Unit
            }
            if (cents != null && cents < 0 && isSharedOffer(row.text)) {
                entries += Entry.SharedOffer(Item(nameOf(row.words).first.ifEmpty { row.text }, null, cents, price.doubtful))
                discountCents -= cents
                continue
            }
            val savingsNote = kind == RowKind.DISCOUNT
            val code = discountCode(row)
            if (savingsNote || code != null || cents != null && cents < 0) {
                entries += Entry.Off(nameOf(row.words).first, cents?.let(::abs), code, savingsNote)
                discountCents += abs(cents ?: 0)
                continue
            }
            val quantity = quantityRow(row.text)
            if (quantity != null) {
                addQuantity(quantity, price)
                continue
            }
            val entry = soldOrUnpriced(row) ?: continue
            if (entry is Entry.Sold) {
                val gross = entry.item.gross
                val repeatsSum = gross == runningCents || gross == runningCents - discountCents
                if (repeatsSum && entries.count { it is Entry.Sold } >= 3) return index
                runningCents += gross
            }
            entries += entry
        }
        return rows.size
    }

    private fun addQuantity(quantity: QuantityRow, price: EndPrice?) {
        val above = entries.lastOrNull()
        val cents = price?.cents
        if (cents != null && above is Entry.Unpriced) {
            entries.removeAt(entries.lastIndex)
            entries += Entry.Sold(Item(above.name, above.code, cents, isDoubtful(price)))
        }
        entries += Entry.Quantity(quantity)
    }

    private fun soldOrUnpriced(row: PrintedRow): Entry? {
        val counted = countedItem(row.text)
        val words = counted?.let { row.words.subList(it.nameStart, it.nameStart + it.nameWords) } ?: row.words
        val (name, code) = nameOf(words)
        if (name.isEmpty()) return null
        val cents = row.price?.cents ?: return Entry.Unpriced(name, code)
        val item = Item(name, code, cents, isDoubtful(row.price))
        if (counted != null) {
            item.quantity = counted.count?.coerceAtLeast(1) ?: impliedCount(cents, counted.unitCents) ?: 1
            if (counted.count != null && counted.count * counted.unitCents != cents) item.doubtful = true
        }
        return Entry.Sold(item)
    }

    private fun impliedCount(cents: Long, unitCents: Long): Int? =
        if (unitCents > 0 && cents % unitCents == 0L) (cents / unitCents).toInt().takeIf { it in 1..99 } else null

    /** Where other prices have a currency sign, one without it may have had the sign read as a digit. */
    private fun isDoubtful(price: EndPrice) =
        price.doubtful || (if (pricesHaveSigns) !price.hasCurrencySign else price.signReadAsLetter)

    // Names

    private fun nameOf(all: List<OcrWord>): Pair<String, String?> {
        var words = withoutFlags(connected(all), hasCodes)
        val code = words.firstOrNull()?.text?.takeIf { hasCodes && CODE.matches(it) }
        if (code != null) words = words.drop(1)
        val name = words.map { it.text }.filterNot { LONG_CODE.matches(it) }.joinToString(" ").trim { it in EDGE_MARKS || it.isWhitespace() }
        return name.takeIf { n -> n.count { it.isLetter() } >= 2 }.orEmpty() to code?.let(::digits)
    }

    /** Text after a wide gap is show-through from the back of the paper or a stray column, not the name. */
    private fun connected(words: List<OcrWord>): List<OcrWord> {
        val start = words.indexOfFirst { it.text.length > 1 }.coerceAtLeast(0)
        val stop = (start + 1..words.lastIndex).firstOrNull { i ->
            words[i].box.left - words[i - 1].box.right > MAX_GAP * words[i].box.height
        }
        return words.take(stop ?: words.size)
    }

    private fun withoutFlags(words: List<OcrWord>, codes: Boolean): List<OcrWord> {
        var rest = words
        while (rest.size > 1 && rest[0].text.length == 1 && rest[0].text[0].isLetter()) {
            val outdented = rest[0].box.right < nameLeft - 0.1 * rest[0].box.height
            val apart = rest[1].box.left - rest[0].box.right > 1.2 * rest[0].box.height
            if (!outdented && !apart && !(codes && CODE.matches(rest[1].text))) break
            rest = rest.drop(1)
        }
        return rest
    }

    // Quantities

    private fun settleQuantities() {
        val quantities = entries.indices.filter { entries[it] is Entry.Quantity }
        fun above(i: Int): Entry? = entries.take(i).lastOrNull { it is Entry.Sold || it is Entry.Unpriced }
        fun below(i: Int): Entry? = entries.getOrNull(i + 1)
        fun fits(i: Int, entry: Entry?) =
            entry is Entry.Sold && (entries[i] as Entry.Quantity).row.explains(entry.item.gross)

        val printedAbove = quantities.count { fits(it, below(it)) && !fits(it, above(it)) } >
            quantities.count { fits(it, above(it)) && !fits(it, below(it)) }
        for (i in quantities) {
            val row = (entries[i] as Entry.Quantity).row
            val likely = if (printedAbove) below(i) else above(i)
            val other = if (printedAbove) above(i) else below(i)
            val owner = likely.takeIf { fits(i, it) } ?: other.takeIf { fits(i, it) }
            when {
                owner is Entry.Sold -> {
                    owner.item.quantity = row.count
                    owner.item.weight = row.weight
                }
                likely is Entry.Sold && row.expectedCents == null -> {
                    if (likely.item.gross % row.count == 0L) likely.item.quantity = row.count
                }
                likely is Entry.Sold && row.sure -> {
                    likely.item.quantity = row.unitCents?.let { impliedCount(likely.item.gross, it) } ?: row.count
                    likely.item.weight = row.weight
                    likely.item.doubtful = true
                }
            }
        }
    }

    // Discounts

    private fun discountCode(row: PrintedRow): String? = SLASH_CODE.find(row.text)?.groupValues?.get(1)?.let(::digits)

    private fun settleDiscounts() {
        for (i in entries.indices) {
            val entry = entries[i]
            if (entry !is Entry.Off) continue
            val above = entries.take(i).lastOrNull { it is Entry.Sold || it is Entry.Unpriced }
            val item = if (entry.code != null) itemWithCode(entry.code, i, above) else (above as? Entry.Sold)?.item
            if (item == null) continue
            val alreadyReduced = entry.savingsNote && (i downTo 1).asSequence().map { entries[it - 1] }
                .takeWhile { it !is Entry.Sold && it !is Entry.Unpriced }.any { it === Entry.RegularPrice }
            when {
                alreadyReduced -> Unit
                entry.cents == null -> item.withheld = true
                entry.cents > item.gross -> {
                    item.doubtful = true
                    if (entry.label.isNotEmpty()) {
                        entries[i] = Entry.Sold(Item(entry.label, null, -entry.cents, doubtful = true))
                    }
                }
                else -> item.discounts += Discount(entry.cents, entry.savingsNote)
            }
        }
    }

    private fun itemWithCode(code: String, at: Int, above: Entry?): Item? {
        val before = entries.take(at).filterIsInstance<Entry.Sold>().map { it.item }.asReversed()
        val after = entries.drop(at).filterIsInstance<Entry.Sold>().map { it.item }
        val sameCode = (before + after).filter { it.code == code }
            .ifEmpty { (before + after).filter { it.code != null && closeCodes(it.code, code) } }
        return sameCode.firstOrNull { it.discounts.isEmpty() }
            ?: sameCode.firstOrNull()
            ?: (above as? Entry.Sold)?.item?.takeIf { it.code == null }
    }

    private companion object {
        const val MAX_GAP = 2.5
        const val EDGE_MARKS = "-\u2013_.,:;|*'\"~=/\\"
        val CODE = Regex("(?=(?:.*\\d){3})[0-9OolISB]{4,14}")
        val LONG_CODE = Regex("\\d{6,}")
        val SLASH_CODE = Regex("^\\W*(?:[A-Z] )?[\\dOolISB]{4,}\\s?/\\s?([\\dOolISB]{3,})\\b")

        fun digits(code: String) = code.map { c ->
            when (c) {
                'O', 'o' -> '0'
                'l', 'I' -> '1'
                'S' -> '5'
                'B' -> '8'
                else -> c
            }
        }.joinToString("").trimStart('0')
    }
}

/** The totals block. Amounts that contradict each other are not reported as if they were certain. */
private class Summary(rows: List<PrintedRow>) {
    private val subtotals = mutableListOf<Long?>()
    private val taxes = mutableListOf<Long?>()
    private val totalTaxes = mutableListOf<Long?>()
    private val totals = mutableListOf<Long>()
    private val paid = mutableListOf<Long>()
    private var offersAfterTotal = 0L

    init {
        for (row in rows) {
            val price = row.price ?: continue
            if (totals.size == 1 && price.cents != null && price.cents < 0) offersAfterTotal += price.cents
            when (kindOf(row.text)) {
                RowKind.SUBTOTAL -> subtotals += price.cents
                RowKind.TAX -> if (totals.isEmpty()) taxes += price.cents
                RowKind.TOTAL_TAX -> totalTaxes += price.cents
                RowKind.TOTAL -> price.cents?.let { totals += it }
                RowKind.TENDER -> price.cents?.let { paid += it }
                else -> Unit
            }
        }
    }

    /** Some stores print a total, take offers off it, and print what is left to pay. */
    private val totalBeforeOffers: Long? =
        totals.firstOrNull()?.takeIf { offersAfterTotal < 0 && it + offersAfterTotal in totals }

    private val subtotal: Long? = subtotals.filterNotNull().firstOrNull() ?: totalBeforeOffers

    private val tax: Long? = run {
        val stated = totalTaxes.firstOrNull() ?: if (null in taxes || taxes.isEmpty()) null else taxes.sumOf { it!! }
        val options = listOfNotNull(stated) + taxes.filterNotNull()
        options.firstOrNull { subtotal != null && subtotal + it in totals } ?: stated
    }

    fun confirms(itemCents: Long): Boolean =
        if (subtotal != null) itemCents == subtotal || itemCents + (tax ?: 0) in totals && looksAlike(itemCents, subtotal)
        else itemCents + (tax ?: 0) in totals + paid

    fun receipt(lines: List<ReceiptLine>): Receipt {
        val itemCents = lines.sumOf { it.totalCents }
        val readings = totals + paid
        val base = when {
            subtotal == null || itemCents == subtotal -> itemCents
            looksAlike(itemCents, subtotal) && itemCents + (tax ?: 0) in totals -> itemCents
            else -> subtotal
        }
        val expected = base + (tax ?: 0) + if (totalBeforeOffers != null) offersAfterTotal else 0
        val total = readings.firstOrNull { it == expected }
            ?: totals.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val contradicted = subtotal != null && tax != null && total != null && looksAlike(total, expected)
        return Receipt(
            lines = lines,
            subtotalCents = subtotal?.takeIf { it == base },
            taxCents = tax.takeUnless { contradicted },
            totalCents = total.takeUnless { contradicted },
        )
    }
}
