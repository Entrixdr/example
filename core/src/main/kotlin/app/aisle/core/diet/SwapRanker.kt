package app.aisle.core.diet

import app.aisle.core.itemKey
import app.aisle.core.quality.ProductRater
import app.aisle.core.quality.ProductRating

/**
 * Picks products to offer instead of one that the diet check could not clear, or, when the diet is no obstacle, instead
 * of one with a poor rating. With a diet set up, every product offered has nothing found against it.
 */
object SwapRanker {
    fun rank(profile: DietProfile, original: ProductFacts, candidates: List<ProductFacts>, limit: Int = 5): List<ProductFacts> {
        val categories = original.categoryTags.map { it.lowercase() }
        val shelf = categories.filter { it !in WIDE_CATEGORIES }.ifEmpty { categories }
        // Lazy, because the search for swaps asks about hundreds of products one by one, and most fail the diet.
        val isAboutDiet by lazy { !profile.isEmpty && DietChecker.check(profile, original).overall != Verdict.NOTHING_FOUND }
        val originalRating by lazy { ProductRater.rate(original) }
        val seenBarcodes = hashSetOf(original.barcodeKey())
        val seenNames = hashSetOf(original.nameKey())
        return candidates
            .filter { it.name.isNotBlank() && (shelf.isEmpty() || closeness(shelf, it) > 0) }
            .filter { profile.isEmpty || DietChecker.check(profile, it).overall == Verdict.NOTHING_FOUND }
            .map { Candidate(it, ProductRater.rate(it), closeness(shelf, it)) }
            .filter { isAboutDiet || it.rating.isBetterThan(originalRating) }
            .sortedWith(BEST_FIRST)
            .map { it.facts }
            .filter { c ->
                val newBarcode = c.barcodeKey()?.let(seenBarcodes::add) ?: true
                val newName = seenNames.add(c.nameKey())
                newBarcode && newName
            }
            .take(limit.coerceAtLeast(0))
    }

    private class Candidate(val facts: ProductFacts, val rating: ProductRating, val closeness: Int)

    private val BEST_FIRST = compareByDescending<Candidate> { it.closeness }
        .thenBy { it.rating.health.grade?.ordinal ?: Int.MAX_VALUE }
        .thenBy { it.rating.artificial.level?.number ?: Int.MAX_VALUE }
        .thenBy { it.rating.artificial.artificialCount }
        .thenByDescending { completeness(it.facts) }

    /** Better on one scale and no worse on the other. An unknown rating is never better. */
    private fun ProductRating.isBetterThan(other: ProductRating): Boolean {
        val health = compare(other.health.grade?.ordinal, health.grade?.ordinal)
        val artificial = compare(other.artificial.level?.number, artificial.level?.number)
        return health >= 0 && artificial >= 0 && health + artificial > 0
    }

    /** Positive when [ours] is lower, which is better on both scales. */
    private fun compare(theirs: Int?, ours: Int?): Int = when {
        theirs == ours || theirs == null -> 0
        ours == null -> -1
        else -> theirs.compareTo(ours)
    }

    /** Too wide to say that two products are alike: bread and orange juice share the first two. */
    private val WIDE_CATEGORIES = setOf(
        "en:plant-based-foods-and-beverages", "en:plant-based-foods", "en:beverages-and-beverages-preparations", "en:groceries", "en:frozen-foods", "en:fresh-foods", "en:fermented-foods",
        "en:canned-foods", "en:dried-products", "en:farming-products", "en:festive-foods",
    )

    /** Shared categories, each counting for more the more specific it is. */
    private fun closeness(shelf: List<String>, candidate: ProductFacts): Int {
        val own = candidate.categoryTags.mapTo(HashSet()) { it.lowercase() }
        return shelf.withIndex().sumOf { (depth, tag) -> if (tag in own) depth + 1 else 0 }
    }

    private fun completeness(p: ProductFacts): Int =
        listOf(p.barcode, p.brand, p.quantityText).count { !it.isNullOrBlank() } + listOf(p.categoryTags, p.labelTags, p.analysisTags).count { it.isNotEmpty() }

    /** Scanners and databases disagree about leading zeros on the same code. */
    private fun ProductFacts.barcodeKey(): String? = barcode?.trim()?.trimStart('0')?.ifEmpty { null }
    private fun ProductFacts.nameKey(): Pair<String, String> = itemKey(name) to itemKey(brand.orEmpty())
}
