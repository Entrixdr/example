package app.aisle.core.receipt

private const val MATCH = 1.0
private const val MISSED = -0.6

/** Items cannot follow a total, so a photo that shows one belongs at the end. */
private const val TOTAL_TOO_EARLY = -1.0
private const val CLEARLY_BETTER = 0.5
private const val MAX_REORDERED = 5
private const val MAX_WAYS = 60
private const val MAX_OVERLAPS = 6

/** With fewer, a photo of an item bought twice would vanish into the first one. */
private const val MIN_INSIDE = 3

/** One way to line up the end of one photo with the start of the next. */
private class Overlap(
    val score: Double, val matches: Int, val nextUsed: Int, private val slot: Slot? = null, private val before: Overlap? = null,
) {
    val slots: List<Slot> get() = generateSequence(this) { it.before }.mapNotNull { it.slot }.toList().asReversed()
}

/** What the overlap says about one printed line: the readings to choose from, the default first. Null leaves it out. */
private class Slot(val readings: List<ReceiptLine?>)

internal fun mergeParts(parts: List<Receipt>): Receipt = PhotoMerger().merge(parts)

private class PhotoMerger {
    private val sameNames = HashMap<Pair<String, String>, Boolean>()

    fun merge(photos: List<Receipt>): Receipt {
        val parts = inOrder(photos)
        val subtotal = parts.lastOrNull { it.subtotalCents != null }?.subtotalCents
        val tax = parts.lastOrNull { it.taxCents != null }?.taxCents
        val total = parts.lastOrNull { it.totalCents != null }?.totalCents
        if (parts.isEmpty()) return Receipt(emptyList(), subtotal, tax, total)

        val ways = parts.drop(1).fold(listOf(parts.first().lines)) { soFar, part ->
            soFar.flatMap { joins(it, part.lines) }.distinct().take(MAX_WAYS)
        }
        val receipts = ways.map { Receipt(it, subtotal, tax, total) }
        return receipts.firstOrNull { it.addsUp == true } ?: receipts.first()
    }

    /** The order the photos came in, unless another one makes clearly more of them continue each other. */
    private fun inOrder(photos: List<Receipt>): List<Receipt> {
        if (photos.size !in 2..MAX_REORDERED) return photos
        val fit = photos.map { above -> photos.map { below -> overlaps(above.lines, below.lines).firstOrNull()?.second?.score ?: 0.0 } }
        val hasTotal = photos.map { it.subtotalCents != null || it.totalCents != null }
        fun score(order: List<Int>) =
            order.zipWithNext { a, b -> fit[a][b] }.sum() + TOTAL_TOO_EARLY * order.dropLast(1).count { hasTotal[it] && !hasTotal[order.last()] }
        val given = photos.indices.toList()
        val best = permutations(given).maxBy(::score)
        return if (score(best) > score(given) + CLEARLY_BETTER) best.map { photos[it] } else photos
    }

    private fun permutations(items: List<Int>): List<List<Int>> =
        if (items.size <= 1) listOf(items) else items.flatMap { first -> permutations(items - first).map { listOf(first) + it } }

    /** Every plausible way to continue [above] with [below], the likeliest first. */
    private fun joins(above: List<ReceiptLine>, below: List<ReceiptLine>): List<List<ReceiptLine>> {
        val joined = overlaps(above, below).take(MAX_OVERLAPS).flatMap { (start, overlap) ->
            choices(overlap.slots).map { above.take(start) + it + below.drop(overlap.nextUsed) }
        }
        return joined + listOf(above + below)
    }

    private fun choices(slots: List<Slot>): List<List<ReceiptLine>> =
        slots.fold(listOf(emptyList<ReceiptLine>())) { soFar, slot ->
            slot.readings.flatMap { reading -> soFar.map { it + listOfNotNull(reading) } }.take(MAX_WAYS)
        }

    private fun overlaps(above: List<ReceiptLine>, below: List<ReceiptLine>): List<Pair<Int, Overlap>> =
        above.indices.mapNotNull { start -> overlapAt(above.subList(start, above.size), below)?.let { start to it } }
            .sortedByDescending { it.second.score }

    /**
     * Lines up [tail] with the start of [next]. Either may lack a line the other has, and all of [next] may lie
     * inside [tail] when it is a second photo of the same stretch.
     */
    private fun overlapAt(tail: List<ReceiptLine>, next: List<ReceiptLine>): Overlap? {
        if (next.isEmpty()) return null
        val best = Array(tail.size + 1) { arrayOfNulls<Overlap>(next.size + 1) }
        best[0][0] = Overlap(0.0, 0, 0)
        for (i in 0..tail.size) for (j in 0..next.size) {
            if (i == 0 && j == 0) continue
            val both = if (i > 0 && j > 0) best[i - 1][j - 1]?.let { match(it, tail[i - 1], next[j - 1], i == tail.size, j) } else null
            val upperOnly = if (i > 0) {
                best[i - 1][j]?.let { Overlap(it.score + MISSED, it.matches, j, Slot(listOf(tail[i - 1])), it) }
            } else {
                null
            }
            val lowerOnly = if (j > 0) best[i][j - 1]?.let { Overlap(it.score + MISSED, it.matches, j, Slot(listOf(next[j - 1])), it) } else null
            best[i][j] = listOfNotNull(both, upperOnly, lowerOnly).maxByOrNull { it.score }
        }
        val inside = (1 until tail.size).mapNotNull { i ->
            best[i][next.size]?.takeIf { it.matches >= MIN_INSIDE }?.let { end ->
                tail.drop(i).fold(end) { soFar, line -> Overlap(soFar.score, soFar.matches, next.size, Slot(listOf(line)), soFar) }
            }
        }
        return (best[tail.size].filterNotNull() + inside).filter { it.matches > 0 && it.score > 0 }.maxByOrNull { it.score }
    }

    private fun match(soFar: Overlap, upper: ReceiptLine, lower: ReceiptLine, atEdge: Boolean, nextUsed: Int): Overlap? {
        if (!sameNames.getOrPut(upper.name to lower.name) { sameName(upper.name, lower.name) }) return null
        val together = if (lower.quantity > upper.quantity) lower else upper
        return when {
            upper.totalCents == lower.totalCents ->
                Overlap(soFar.score + MATCH, soFar.matches + 1, nextUsed, Slot(listOf(together)), soFar)
            // The discount under the last line of a photo may be below its edge.
            atEdge && lower.totalCents < upper.totalCents ->
                Overlap(soFar.score + MATCH / 2, soFar.matches + 1, nextUsed, Slot(listOf(lower, upper)), soFar)
            else -> Overlap(soFar.score, soFar.matches, nextUsed, Slot(listOf(null, upper, lower)), soFar)
        }
    }
}
