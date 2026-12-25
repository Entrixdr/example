package app.aisle.core.quality

import app.aisle.core.diet.Verdict
import java.util.Locale

object ProductRanker {
    /** Best first. A product listed twice, by barcode, is kept as last seen. Ties keep the order they came in. */
    fun rank(products: List<RatedProduct>, by: RankBy): List<RatedProduct> =
        latestOfEach(products).sortedWith(if (by == RankBy.HEALTHIEST) HEALTHIEST else LEAST_ARTIFICIAL)

    private fun latestOfEach(products: List<RatedProduct>): List<RatedProduct> {
        val seen = HashSet<String>()
        return products.asReversed().filter { product ->
            val barcode = sameBarcode(product.facts.barcode)
            barcode == null || seen.add(barcode)
        }.asReversed()
    }

    /** A 12-digit US barcode and the same one padded to 13 digits are one product. */
    private fun sameBarcode(barcode: String?): String? = barcode?.trim()?.ifEmpty { null }?.let { it.trimStart('0').ifEmpty { it } }

    /** Can't-tell comes after nothing-found, because missing data must not look like a good result. */
    private fun dietTier(product: RatedProduct): Int {
        val report = product.diet ?: return 0
        val worst = (report.findings.map { it.verdict } + report.overall).max()
        return when (worst) {
            Verdict.NOTHING_FOUND -> 0
            Verdict.UNKNOWN -> 1
            Verdict.MAY_CONTAIN -> 2
            Verdict.CONFLICT -> 3
        }
    }

    private val grade = compareBy<RatedProduct> { it.rating.health.grade?.ordinal ?: Int.MAX_VALUE }
    private val level = compareBy<RatedProduct> { it.rating.artificial.level?.number ?: Int.MAX_VALUE }
    private val artificialCount = compareBy<RatedProduct> { it.rating.artificial.artificialCount }
    private val otherCount = compareBy<RatedProduct> { it.rating.artificial.additives.size - it.rating.artificial.artificialCount }
    private val name = compareBy<RatedProduct> { it.facts.name.trim().lowercase(Locale.ROOT) }

    private val HEALTHIEST: Comparator<RatedProduct> =
        compareBy(::dietTier).then(grade).then(level).then(artificialCount).then(otherCount).then(name)

    private val LEAST_ARTIFICIAL: Comparator<RatedProduct> =
        compareBy(::dietTier).then(level).then(artificialCount).then(otherCount).then(grade).then(name)
}
