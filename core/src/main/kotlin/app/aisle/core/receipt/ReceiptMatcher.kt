package app.aisle.core.receipt

import app.aisle.core.CartMath
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong

object ReceiptMatcher {
    /** A rival this close in name score makes a match uncertain. */
    private const val CLOSE = 0.15
    private const val PRICE_SUPPORT = 0.08

    /**
     * Pairs cart entries with receipt lines by name. Price breaks ties, and lets half a name do when it is exactly the
     * one expected. When an entry's quantity is spread over
     * several single lines, its match holds one line with their summed quantity and total.
     *
     * [PriceDifference.certain] is stricter than [ReceiptMatch.certain]: it also needs the quantities to agree, the
     * receipt to add up, and nothing to hint at a different product or an offer taken off elsewhere on the receipt.
     */
    fun match(cart: List<CartEntry>, receipt: Receipt): ReceiptReport {
        val lines = receipt.lines
        val offers = offersIn(receipt)
        val unclaimed = offers.toMutableList()
        val names = NameMatcher(ownBrandMarks(lines.map { it.name }))
        val evidence = cart.map { entry -> lines.map { names.evidence(entry.name, it.name) } }
        val worth = cart.mapIndexed { i, entry -> lines.mapIndexed { j, line -> worth(evidence[i][j], entry, line) } }
        val lineOf = bestAssignment(worth)

        val taken = lineOf.filterNotNull().toMutableSet()
        val matches = mutableListOf<ReceiptMatch>()
        val differences = mutableListOf<PriceDifference>()
        for ((i, entry) in cart.withIndex()) {
            val j = lineOf[i] ?: continue
            val shares = listOf(j) + repeatsOf(j, entry.quantity, lines, taken)
            taken += shares
            val line = if (shares.size == 1) lines[j] else lines[j].copy(
                quantity = shares.sumOf { lines[it].quantity },
                totalCents = shares.sumOf { lines[it].totalCents },
            )
            val certain = evidence[i][j].strong && !hasRival(i, j, evidence, lines, shares)
            // At two prices they may be two products, or one line may be for two whose quantity was not read.
            val onePrice = shares.all { lines[it].totalCents * lines[j].quantity == lines[j].totalCents * lines[it].quantity }
            matches += ReceiptMatch(entry, line, certain)
            differenceOf(entry, line, receipt.addsUp, offers, unclaimed)?.let { (expected, plausible) ->
                differences += PriceDifference(entry, line, expected, line.totalCents - expected, certain && onePrice && plausible)
            }
        }
        return ReceiptReport(
            matches = matches,
            differences = differences.sortedByDescending { it.differenceCents },
            notOnReceipt = cart.filterIndexed { i, _ -> lineOf[i] == null },
            notInCart = lines.filterIndexed { j, _ -> j !in taken },
        )
    }

    /** Cubed so that one clear pair outweighs two mediocre ones. */
    private fun worth(evidence: NameEvidence, entry: CartEntry, line: ReceiptLine): Double {
        if (evidence.score < NameEvidence.HALF || line.totalCents < 0) return 0.0
        val ratio = priceRatio(entry, line)
        if (evidence.score < NameEvidence.PLAUSIBLE && ratio != 1.0) return 0.0
        if (ratio != null && !evidence.strong && evidence.score < 0.8 && ratio !in 0.6..1.6) return 0.0
        val support = if (ratio == null) 0.0 else (1 - abs(ln(ratio)) / ln(2.0)).coerceAtLeast(0.0) * PRICE_SUPPORT
        return evidence.score.pow(3) + support
    }

    /** Charged over expected for the closer of the two readings: whole line or single unit. */
    private fun priceRatio(entry: CartEntry, line: ReceiptLine): Double? {
        val expected = CartMath.lineCents(entry.quantity, entry.priceCents, entry.multiBuy)
        val single = CartMath.lineCents(1, entry.priceCents, entry.multiBuy)
        return listOfNotNull(
            expected?.takeIf { it > 0 }?.let { line.totalCents.toDouble() / it },
            single?.takeIf { it > 0 }?.let { line.totalCents.toDouble() / line.quantity / it },
        ).filter { it > 0 }.minByOrNull { abs(ln(it)) }
    }

    /** Free lines that are the same product again, as many as the cart entry still needs. */
    private fun repeatsOf(j: Int, wanted: Int, lines: List<ReceiptLine>, taken: Set<Int>): List<Int> {
        val unit = lines[j].totalCents / lines[j].quantity
        var missing = wanted - lines[j].quantity
        return lines.indices
            .filter { it != j && it !in taken && weightIn(lines[it].name) == null && sameName(lines[it].name, lines[j].name) }
            .sortedBy { abs(lines[it].totalCents / lines[it].quantity - unit) }
            .filter { k -> (lines[k].quantity <= missing).also { fits -> if (fits) missing -= lines[k].quantity } }
    }

    private fun hasRival(
        i: Int, j: Int, evidence: List<List<NameEvidence>>, lines: List<ReceiptLine>, shares: List<Int>,
    ): Boolean {
        val close = evidence[i][j].score - CLOSE
        val otherLine = lines.indices.any { k ->
            val interchangeable = lines[k].totalCents == lines[j].totalCents && lines[k].quantity == lines[j].quantity &&
                sameName(lines[k].name, lines[j].name)
            k !in shares && !interchangeable && evidence[i][k].score >= maxOf(close, NameEvidence.PLAUSIBLE)
        }
        val otherEntry = evidence.indices.any { it != i && evidence[it][j].score >= maxOf(close, NameEvidence.PLAUSIBLE) }
        return otherLine || otherEntry
    }

    /** Amounts taken off without saying which item they were for. */
    private fun offersIn(receipt: Receipt): List<Long> {
        val beforeOffers = receipt.subtotalCents?.plus(receipt.taxCents ?: 0)
        val afterTotal = if (beforeOffers == null || receipt.totalCents == null) 0 else beforeOffers - receipt.totalCents
        return (receipt.lines.map { -it.totalCents } + afterTotal).filter { it > 0 }
    }

    /**
     * Expected cost and whether a difference from it can be taken at face value. Null when there is none, also because one of the
     * [unclaimed] offers explains it, which is then used up.
     */
    private fun differenceOf(
        entry: CartEntry, line: ReceiptLine, addsUp: Boolean?, offers: List<Long>, unclaimed: MutableList<Long>,
    ): Pair<Long, Boolean>? {
        val expected = CartMath.lineCents(entry.quantity, entry.priceCents, entry.multiBuy) ?: return null
        val charged = line.totalCents
        if (charged == expected || entry.multiBuy != null && unclaimed.remove(charged - expected)) return null
        val weight = weightIn(line.name)
        if (weight != null && entry.priceCents != null) {
            val byWeight = (weight.substringBefore(' ').replace(',', '.').toDouble() * entry.priceCents).roundToLong()
            if (abs(byWeight - charged) <= 1) return null
        }
        // Where the shelf only gave a price for two, nobody knows what one costs.
        val isPriced = entry.priceCents != null || entry.multiBuy == null || entry.quantity % entry.multiBuy.quantity == 0
        val plausible = isPriced && weight == null &&
            line.quantity == entry.quantity &&
            expected > 0 && charged.toDouble() / expected in 0.5..1.99 &&
            addsUp == true &&
            (charged < expected || charged - expected > offers.sum())
        return expected to plausible
    }
}
