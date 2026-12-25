package app.aisle.core.diet

import app.aisle.core.itemKey

/** Picks products to offer instead of one that conflicts with someone's diet. */
object SwapRanker {
    fun rank(profile: DietProfile, original: ProductFacts, candidates: List<ProductFacts>, limit: Int = 5): List<ProductFacts> {
        val shelf = original.categoryTags.map { it.lowercase() }
        val seenBarcodes = hashSetOf(original.barcodeKey())
        val seenNames = hashSetOf(original.nameKey())
        return candidates
            .filter { it.name.isNotBlank() && DietChecker.check(profile, it).overall == Verdict.NOTHING_FOUND }
            .sortedWith(compareByDescending<ProductFacts> { closeness(shelf, it) }.thenByDescending(::completeness))
            .filter { c ->
                val newBarcode = c.barcodeKey()?.let(seenBarcodes::add) ?: true
                val newName = seenNames.add(c.nameKey())
                newBarcode && newName
            }
            .take(limit.coerceAtLeast(0))
    }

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
