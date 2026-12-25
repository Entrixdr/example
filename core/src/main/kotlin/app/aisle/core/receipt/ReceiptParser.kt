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
     * Joins overlapping photos of one receipt. Up to five may come in any order, as long as they overlap; otherwise
     * they are taken top to bottom. Lines two photos share are kept once, and so is a photo taken twice. A line the
     * two photos disagree about is left out unless the printed subtotal settles it.
     */
    fun merge(parts: List<Receipt>): Receipt = mergeParts(parts)
}

private fun kindOf(row: PrintedRow) = kindOf(row.text, row.price?.cents)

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
    /** A name whose price was not read, or a price whose name was not. What follows may belong to it. */
    class Unpriced(val name: String, val code: String?) : Entry
    /** [mayRepeat] when it may only say what was taken off already, so that the sum has to vouch for it. */
    class SharedOffer(val item: Item, val mayRepeat: Boolean = false) : Entry
    class Quantity(val row: QuantityRow) : Entry
    object RegularPrice : Entry
    /** [cents] is null when the amount was not read. */
    class Off(val label: String, val cents: Long?, val code: String?, val savingsNote: Boolean) : Entry
}

private class ReceiptReader(rows: List<PrintedRow>) {
    private val hasCodes = rows.filter { it.price != null && it.words.isNotEmpty() }.let { priced ->
        val coded = priced.count { row -> row.words.take(2).any { CODE.matches(it.text) || STUCK_CODE.containsMatchIn(it.text) } }
        coded >= 2 && coded >= 0.4 * priced.size
    }
    private val rows = if (hasCodes) rows.map { it.copy(words = cutCodes(it.words)) } else rows
    private val prices = rows.mapNotNull { it.price }.filter { it.cents != null }

    /** Shops print a sign on every item or on none, so a few are enough to miss it on the others. */
    private val pricesHaveSigns = rows.filter { it.price?.cents != null && kindOf(it) == RowKind.OTHER }.let { items ->
        items.count { it.price!!.hasCurrencySign }.let { it >= 2 && it >= 0.15 * items.size }
    }

    /** Every item starts with how many: "1 CARROTS". */
    private val hasCounts = rows.filter { it.price?.cents != null && kindOf(it) == RowKind.OTHER }.let { items ->
        items.count { it.words.size > 1 && COUNT.matches(it.words[0].text) } >= 0.6 * items.size &&
            items.count { it.words.size > 1 && it.words[0].text == "1" } >= 2
    }
    private val nameLeft = median(rows.filter { it.price != null }.mapNotNull { row ->
        row.words.firstOrNull { it.text.length > 1 }?.box?.left?.toDouble()
    }) ?: 0.0
    private val entries = mutableListOf<Entry>()

    fun read(): Receipt {
        val end = readItems()
        val summary = Summary(rows.drop(end), ::signMayBeDigit)
        settleQuantities()
        settleDiscounts()
        val items = entries.mapNotNull { (it as? Entry.Sold)?.item ?: (it as? Entry.SharedOffer)?.item }.filter { !it.withheld }
        val offers = entries.mapNotNull { (it as? Entry.SharedOffer)?.item }.toSet()
        val repeats = entries.mapNotNull { (it as? Entry.SharedOffer)?.takeIf { offer -> offer.mayRepeat }?.item }.toSet()
        val candidates = sequence {
            for (kept in listOf(items, items.filter { !it.doubtful })) {
                for (takeSavings in listOf(true, false)) for (left in listOf(emptySet(), repeats)) yield((kept - left).map { it.line(takeSavings) })
                for (takeSavings in listOf(true, false)) yield((kept - offers).map { it.line(takeSavings) })
            }
        }
        val lines = candidates.firstOrNull { c -> summary.confirms(c.sumOf { it.totalCents }) }
            ?: items.filter { !it.doubtful && !(summary.isBeforeOffers && it in offers) }.map { it.line(takeSavings = true) }
        return summary.receipt(lines)
    }

    /** Fills [entries] and returns the index of the first row that belongs to the totals. */
    private fun readItems(): Int {
        var runningCents = 0L
        var discountCents = 0L
        for ((index, row) in rows.withIndex()) {
            val price = row.price
            val cents = price?.cents
            val kind = kindOf(row)
            when (kind) {
                RowKind.SUBTOTAL, RowKind.TAX, RowKind.TOTAL_TAX, RowKind.TOTAL ->
                    if (price != null || runningCents > 0) return index
                RowKind.VAT_TABLE -> if (runningCents > 0) return index else continue
                RowKind.TENDER ->
                    if (cents != null && runningCents > 0 && (cents >= runningCents || cents == 0L)) return index
                RowKind.HEADING_OR_COUNT -> continue
                RowKind.REGULAR_PRICE -> {
                    entries += Entry.RegularPrice
                    continue
                }
                RowKind.DISCOUNT, RowKind.OTHER -> Unit
            }
            if (cents != null && nameOf(row.words).first.isEmpty() && isPaidBelow(index, cents, runningCents - discountCents)) return index
            val offer = cents?.let { sharedOffer(row, it) ?: offWholeShop(row, it, kind) }
            if (offer != null) {
                entries += offer
                discountCents -= offer.item.gross
                continue
            }
            val savingsNote = kind == RowKind.DISCOUNT
            if (savingsNote && cents == null && isForWholeShop(row.text)) continue
            val code = discountCode(row)
            val name = nameOf(row.words).first
            if (cents != null && cents < 0 && !savingsNote && code == null && name.isNotEmpty() && !namesAReduction(row.text)) {
                addStrayNegative(name, cents)
                continue
            }
            if (cents != null && cents < 0 && row.words.none { w -> w.text.any(Char::isLetterOrDigit) }) {
                // Without its label this may be an offer several items earned.
                (entries.lastOrNull { it is Entry.Sold || it is Entry.Unpriced } as? Entry.Sold)?.item?.withheld = true
                discountCents += abs(cents)
                continue
            }
            if (savingsNote || code != null || cents != null && cents < 0) {
                entries += Entry.Off(name, cents?.let(::abs), code, savingsNote)
                discountCents += abs(cents ?: 0)
                continue
            }
            val quantity = quantityRow(row.text)
            if (quantity != null) {
                addQuantity(quantity, price)
                continue
            }
            if (cents != null && name.isEmpty()) {
                entries += Entry.Unpriced("", null)
                continue
            }
            val entry = soldOrUnpriced(row) ?: continue
            if (entry is Entry.Sold) {
                val gross = entry.item.gross
                val repeatsSum = (gross == runningCents || gross == runningCents - discountCents) &&
                    !hasItemsBelow(index, runningCents - discountCents) && !isInTotalBelow(index, runningCents - discountCents + gross)
                if ((repeatsSum || isPaidBelow(index, gross, runningCents - discountCents)) && entries.count { it is Entry.Sold } >= 3) return index
                if (!entry.item.doubtful) runningCents += gross
            }
            entries += entry
        }
        return rows.size
    }

    /** An amount no smaller than the items so far that a later total or payment repeats is the total, whatever its label says. */
    private fun isPaidBelow(index: Int, cents: Long, soFar: Long): Boolean = soFar in 1..cents &&
        rows.drop(index + 1).any { it.price?.cents == cents && kindOf(it) in listOf(RowKind.TENDER, RowKind.TOTAL) }

    /** The total is twice as much, so the row that repeats the sum so far was the last item. */
    private fun isInTotalBelow(index: Int, withIt: Long): Boolean =
        rows.drop(index + 1).any { it.price?.cents == withIt && kindOf(it) in listOf(RowKind.SUBTOTAL, RowKind.TOTAL) }

    /** An item may cost just what all those above it do. A subtotal has nothing but totals and payments below it. */
    private fun hasItemsBelow(index: Int, soFar: Long): Boolean =
        (index + 1..rows.lastIndex).asSequence().takeWhile { kindOf(rows[it]) !in ENDS }.any { i ->
            val cents = rows[i].price?.cents
            cents != null && cents > 0 && kindOf(rows[i]) == RowKind.OTHER && quantityRow(rows[i].text) == null &&
                nameOf(rows[i].words).first.isNotEmpty() && !isPaidBelow(i, cents, soFar)
        }

    /**
     * A reduction earned by several items. "3 for £10" with £1.34 beside it can only be one, whether or not its minus
     * was read; "Meal Deal £3.99" without a minus could be a price, so only the sum can vouch for it.
     */
    private fun sharedOffer(row: PrintedRow, cents: Long): Entry.SharedOffer? {
        if (!isSharedOffer(row.text)) return null
        val asked = offerPrice(row.text)
        val inferred = cents > 0
        if (inferred && (asked == null || cents >= asked)) return null
        return Entry.SharedOffer(Item(nameOf(row.words).first.ifEmpty { row.text }, null, -abs(cents), isDoubtful(row.price!!)))
    }

    /** "£5 OFF YOUR SHOP" and staff discount. */
    private fun offWholeShop(row: PrintedRow, cents: Long, kind: RowKind): Entry.SharedOffer? {
        if (!isForWholeShop(row.text) || discountCode(row) != null || cents > 0 && kind != RowKind.DISCOUNT) return null
        val mayRepeat = cents > 0 || isSumOfSavings(row.text)
        return Entry.SharedOffer(Item(nameOf(row.words).first.ifEmpty { row.text }, null, -abs(cents), isDoubtful(row.price!!) || mayRepeat), mayRepeat)
    }

    /**
     * A product name with a minus after its price is either a refund or a mark such as "<" read as a minus. Neither
     * the row nor a discount on the item above can be told from the other without the sum.
     */
    private fun addStrayNegative(name: String, cents: Long) {
        (entries.lastOrNull { it is Entry.Sold } as? Entry.Sold)?.item?.doubtful = true
        entries += Entry.Sold(Item(name, null, cents, doubtful = true))
    }

    private fun addQuantity(quantity: QuantityRow, price: EndPrice?) {
        val above = entries.lastOrNull()
        val cents = price?.cents
        if (cents != null && above is Entry.Unpriced && above.name.isNotEmpty() && quantity.expectedCents != null) {
            entries.removeAt(entries.lastIndex)
            entries += Entry.Sold(Item(above.name, above.code, cents, isDoubtful(price)))
        }
        // An amount beside a unit price is a row of its own whose name was not read.
        if (cents == null || quantity.count != null) entries += Entry.Quantity(quantity)
    }

    private fun soldOrUnpriced(row: PrintedRow): Entry? {
        val counted = countedItem(row.text) ?: countedWithoutUnitPrice(row)
        val words = counted?.let { row.words.subList(it.nameStart, it.nameStart + it.nameWords) } ?: row.words
        val (name, code) = nameOf(words)
        if (name.isEmpty()) return null
        val cents = row.price?.cents ?: return Entry.Unpriced(name, code)
        val item = Item(name, code, cents, isDoubtful(row.price))
        if (counted?.unitCents != null) {
            item.quantity = counted.count?.coerceAtLeast(1) ?: impliedCount(cents, counted.unitCents) ?: 1
            // Equal amounts in both columns settle a smudge, but a sign read as a digit goes wrong in both alike.
            val agree = (counted.count ?: 1) * counted.unitCents == cents
            item.doubtful = !agree || signMayBeDigit(row.price)
        } else if (counted?.count != null) {
            item.quantity = counted.count.coerceAtLeast(1)
        }
        return Entry.Sold(item)
    }

    private fun countedWithoutUnitPrice(row: PrintedRow): CountedItem? =
        if (hasCounts && row.words.size > 1 && COUNT.matches(row.words[0].text)) {
            CountedItem(1, row.words.size - 1, row.words[0].text.toInt(), null)
        } else {
            null
        }

    /**
     * A price whose first digit may be the currency sign: other prices have a sign and this one lacks it, or it is no
     * wider than prices one digit shorter.
     */
    private fun signMayBeDigit(price: EndPrice) =
        price.mayStartWithSign() && (pricesHaveSigns || noWiderThanShortOnes(price, prices))

    private fun isDoubtful(price: EndPrice) =
        price.doubtful || price.signReadAsLetter && !pricesHaveSigns || signMayBeDigit(price)

    // Names

    /** "647465AVOCADOS" is a code and a name. */
    private fun cutCodes(words: List<OcrWord>): List<OcrWord> = words.flatMapIndexed { i, word ->
        val length = STUCK_CODE.find(word.text)?.takeIf { i < 2 }?.groupValues?.get(1)?.length ?: return@flatMapIndexed listOf(word)
        val cut = word.box.left + word.box.width * length / word.text.length
        listOf(OcrWord(word.text.take(length), word.box.copy(right = cut)), OcrWord(word.text.drop(length), word.box.copy(left = cut)))
    }

    private fun nameOf(all: List<OcrWord>): Pair<String, String?> {
        var words = withoutFlags(connected(all), hasCodes)
        val code = words.firstOrNull()?.text?.takeIf { hasCodes && CODE.matches(it) }
        if (code != null) words = words.drop(1)
        val name = words.map { it.text }.filterNot { LONG_CODE.matches(it) }.joinToString(" ").trim { it in EDGE_MARKS || it.isWhitespace() }
        return name.takeIf { n -> n.count { it.isLetter() } >= 2 }.orEmpty() to code?.let(::digits)
    }

    /** Text after a wide gap is show-through from the back of the paper or a stray column, not the name. */
    private fun connected(words: List<OcrWord>): List<OcrWord> {
        val first = words.indexOfFirst { it.text.length > 1 }.coerceAtLeast(0)
        val start = if (hasCodes && words.getOrNull(first)?.let { CODE.matches(it.text) } == true) first + 1 else first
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
                    owner.item.quantity = row.count ?: impliedCount(owner.item.gross, row.unitCents!!)!!
                    owner.item.weight = row.weight
                }
                row.count == null -> Unit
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
                entry.cents > item.gross - (if (entry.savingsNote) 0 else item.discounts.sumOf { it.cents }) -> {
                    item.doubtful = true
                    if (entry.label.isNotEmpty()) {
                        entries[i] = Entry.Sold(Item(entry.label, null, -entry.cents, doubtful = true))
                    }
                }
                else -> {
                    // The item the second one was printed under was not read.
                    if (entry.code != null && item.discounts.isNotEmpty()) item.doubtful = true
                    item.discounts += Discount(entry.cents, entry.savingsNote)
                }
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
        val ENDS = setOf(RowKind.SUBTOTAL, RowKind.TAX, RowKind.TOTAL_TAX, RowKind.TOTAL, RowKind.TENDER)
        const val EDGE_MARKS = "-\u2013_.,:;|*'\"~=/\\"
        val COUNT = Regex("\\d{1,2}")
        val CODE = Regex("(?=(?:.*\\d){3})[0-9OolISB]{4,14}")
        val STUCK_CODE = Regex("^(\\d{4,14})(?=\\p{L}[\\p{L}0]{2})")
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
private class Summary(rows: List<PrintedRow>, signMayBeDigit: (EndPrice) -> Boolean) {
    private val subtotals = mutableListOf<Long?>()
    private val taxes = mutableListOf<Long?>()
    private val totalTaxes = mutableListOf<Long?>()
    private val totals = mutableListOf<Long>()
    private val paid = mutableListOf<Long>()
    private var offers = 0L

    /** Amounts whose first digit may be the currency sign. They would agree with items misread the same way. */
    private val unsure = rows.mapNotNull { it.price }.filter(signMayBeDigit).mapNotNull { it.cents }.toSet()

    /** Some stores print a total, take offers off it, and print what is left to pay. */
    private var totalBeforeOffers: Long? = null

    /** The subtotal counts items at full price, so offers printed among them are not part of it. */
    var isBeforeOffers = false
        private set

    init {
        val owed = rows.map { row -> row.price?.cents to kindOf(row) }
        for ((i, row) in rows.withIndex()) {
            val price = row.price ?: continue
            val cents = price.cents
            val kind = owed[i].second
            if (cents != null && cents < 0 && (totals.size == 1 || isBeforeOffers && totals.isEmpty())) offers += cents
            when (kind) {
                RowKind.SUBTOTAL -> {
                    subtotals += cents
                    if (row.text.contains("bef", ignoreCase = true)) isBeforeOffers = true
                }
                RowKind.TAX -> if (totals.isEmpty()) taxes += cents
                RowKind.TOTAL_TAX -> totalTaxes += cents
                RowKind.TOTAL -> if (cents != null) {
                    if (totals.size == 1 && offers < 0 && cents < totals.single()) totalBeforeOffers = totals.single()
                    totals += cents
                }
                RowKind.TENDER -> if (cents != null) paid += cents
                RowKind.OTHER -> if (cents != null && cents > 0 && totals.isEmpty() && owed.drop(i + 1).any { it == cents to RowKind.TENDER }) totals += cents
                else -> Unit
            }
        }
        if (totalBeforeOffers != null) isBeforeOffers = true
    }

    private val subtotal: Long? = subtotals.filterNotNull().firstOrNull() ?: totalBeforeOffers

    /** What the total is made of when it is not simply subtotal and tax. */
    private val afterOffers: List<Long> = if (isBeforeOffers) totals.filter { subtotal != null && it <= subtotal } else emptyList()

    private val tax: Long? = run {
        val stated = totalTaxes.firstOrNull() ?: if (null in taxes || taxes.isEmpty()) null else taxes.sumOf { it!! }
        val options = listOfNotNull(stated) + taxes.filterNotNull()
        options.firstOrNull { subtotal != null && subtotal + it in totals } ?: stated
    }

    fun confirms(itemCents: Long): Boolean {
        val withTax = itemCents + (tax ?: 0)
        if (subtotal == null) return withTax !in unsure && withTax in totals + paid
        return itemCents == subtotal && subtotal !in unsure ||
            withTax in totals && withTax !in unsure && looksAlike(itemCents, subtotal)
    }

    fun receipt(lines: List<ReceiptLine>): Receipt {
        val itemCents = lines.sumOf { it.totalCents }
        val readings = totals + paid
        val base = when {
            subtotal == null || itemCents == subtotal -> itemCents
            looksAlike(itemCents, subtotal) && itemCents + (tax ?: 0) in totals -> itemCents
            else -> subtotal
        }
        val expected = base + (tax ?: 0) + if (isBeforeOffers) offers else 0
        val total = readings.firstOrNull { it == expected }
            ?: afterOffers.lastOrNull()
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
