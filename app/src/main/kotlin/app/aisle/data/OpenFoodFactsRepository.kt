package app.aisle.data

import app.aisle.core.diet.ProductFacts
import app.aisle.data.db.ProductDao
import app.aisle.data.db.ProductEntity

internal class OpenFoodFactsRepository(
    private val dao: ProductDao,
    private val client: OpenFoodFactsClient,
    private val clock: () -> Long,
) : ProductRepository {
    override suspend fun lookup(barcode: String): ProductResult {
        val readings = Barcode.readings(barcode)
        val cached = readings.firstNotNullOfOrNull { dao.product(it.cacheKey) }
        if (cached != null && clock() - cached.fetchedAtMillis in 0 until FRESH_MILLIS) return cached.toResult()
        for (reading in readings.sortedByDescending { it.cacheKey == cached?.barcode }) {
            when (val fetched = client.product(reading.code)) {
                is Fetched.Ok -> {
                    val now = clock()
                    dao.save(fetched.facts.toEntity(reading.cacheKey, now))
                    return ProductResult.Found(fetched.facts, now, fromCache = false)
                }
                Fetched.Missing -> dao.delete(reading.cacheKey)
                is Fetched.Failed -> return cached?.toResult() ?: ProductResult.Failed(fetched.reason)
            }
        }
        return ProductResult.NotFound
    }

    override suspend fun swapCandidates(facts: ProductFacts): SwapResult {
        val self = facts.barcode?.let(Barcode::readings).orEmpty().map { it.cacheKey }
        return SwapResult.Candidates(
            dao.sharing(usefulCategories(facts.categoryTags), except = self, limit = MAX_SWAPS).map { it.toFacts() },
        )
    }

    private companion object {
        const val FRESH_MILLIS = 30L * 24 * 60 * 60 * 1000
        const val MAX_SWAPS = 40
    }
}

private val categoryTag = Regex("[a-z]{2}:[a-z0-9]+(-[a-z0-9]+)*")

/** Categories that say too little about what kind of food it is: marinara and crisps are both vegetable-based. */
private val tooBroad = setOf(
    "beverages", "beverages-and-beverages-preparations", "breakfasts", "canned-foods", "cereals-and-potatoes",
    "cereals-and-their-products", "dairies", "desserts", "dried-products", "farming-products", "fermented-foods",
    "food", "foods", "fresh-foods", "frozen-foods", "fruits-and-vegetables-based-foods", "groceries", "incorrect-product-type",
    "legumes-and-their-products", "meals", "meats-and-their-products", "non-alcoholic-beverages", "non-food-products",
    "null", "nuts-and-their-products", "open-beauty-facts", "open-pet-food-facts", "open-products-facts", "organic",
    "plant-based", "plant-based-beverages", "plant-based-foods", "plant-based-foods-and-beverages",
    "refrigerated-foods", "snacks", "specific-products", "sweet-snacks", "undefined", "unknown",
    "unsweetened-beverages", "vegan-products", "vegetable-based-foods-and-beverages",
)

/**
 * Contributors' own words are among the tags too. Official ones are lower-case ASCII with hyphens, which most of the
 * others are not.
 */
private fun usefulCategories(tags: List<String>): List<String> =
    tags.filter { it.matches(categoryTag) && it.substringAfter(':') !in tooBroad }.distinct().takeLast(MAX_CATEGORIES)

/** Real products have up to a few dozen. SQLite refuses a query with more than 999 values. */
private const val MAX_CATEGORIES = 100

private fun ProductEntity.toResult() = ProductResult.Found(toFacts(), fetchedAtMillis, fromCache = true)

private fun ProductEntity.toFacts() = ProductFacts(
    barcode = listedCode, name = name, brand = brand, quantityText = quantityText, ingredientsText = ingredientsText,
    ingredientsLanguage = ingredientsLanguage, allergenTags = allergenTags.toSet(), tracesTags = tracesTags.toSet(),
    analysisTags = analysisTags.toSet(), labelTags = labelTags.toSet(), categoryTags = categoryTags,
)

private fun ProductFacts.toEntity(cacheKey: String, now: Long) = ProductEntity(
    barcode = cacheKey, listedCode = barcode.orEmpty(), name = name, brand = brand, quantityText = quantityText,
    ingredientsText = ingredientsText, ingredientsLanguage = ingredientsLanguage, allergenTags = allergenTags.toList(),
    tracesTags = tracesTags.toList(), analysisTags = analysisTags.toList(), labelTags = labelTags.toList(),
    categoryTags = categoryTags, fetchedAtMillis = now,
)
