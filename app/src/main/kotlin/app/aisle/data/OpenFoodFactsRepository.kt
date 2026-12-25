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
        val wanted = Barcode.parse(barcode) ?: return ProductResult.NotFound
        val cached = dao.product(wanted.cacheKey)
        if (cached != null && clock() - cached.fetchedAtMillis in 0 until FRESH_MILLIS) return cached.toResult()
        return when (val fetched = client.product(wanted.code)) {
            is Fetched.Ok -> {
                val now = clock()
                dao.save(listOf(fetched.value.toEntity(wanted.cacheKey, now)))
                ProductResult.Found(fetched.value, now, fromCache = false)
            }
            Fetched.Missing -> {
                dao.delete(wanted.cacheKey)
                ProductResult.NotFound
            }
            is Fetched.Failed -> cached?.toResult() ?: ProductResult.Failed(fetched.reason)
        }
    }

    override suspend fun swapCandidates(facts: ProductFacts): SwapResult {
        val category = usefulCategory(facts.categoryTags) ?: return SwapResult.Candidates(emptyList())
        val self = facts.barcode?.let(::cacheKey)
        return when (val fetched = client.search(category)) {
            is Fetched.Ok -> {
                val products = fetched.value.distinctBy { cacheKey(it.barcode.orEmpty()) }
                val now = clock()
                dao.save(products.map { it.toEntity(cacheKey(it.barcode.orEmpty()), now) })
                SwapResult.Candidates(products.others(self))
            }
            Fetched.Missing -> SwapResult.Candidates(emptyList())
            is Fetched.Failed -> {
                val known = dao.inCategory(category, CACHED_SWAPS).map { it.toFacts() }.others(self)
                if (known.isEmpty()) SwapResult.Failed(fetched.reason) else SwapResult.Candidates(known)
            }
        }
    }

    private fun List<ProductFacts>.others(self: String?) =
        filter { it.name.isNotBlank() && cacheKey(it.barcode.orEmpty()) != self }

    private companion object {
        const val FRESH_MILLIS = 30L * 24 * 60 * 60 * 1000
        const val CACHED_SWAPS = 41
    }
}

/** Codes made up by Open Food Facts for products without a barcode are kept as they are. */
private fun cacheKey(code: String): String = Barcode.parse(code)?.cacheKey ?: code

private val categoryTag = Regex("[a-z]{2}:[a-z0-9]+(-[a-z0-9]+)*")

/** Categories that say nothing about what kind of food it is. */
private val tooBroad = setOf(
    "beverages", "beverages-and-beverages-preparations", "canned-foods", "dried-products", "farming-products", "food",
    "foods", "fresh-foods", "frozen-foods", "groceries", "incorrect-product-type", "non-food-products", "null",
    "open-beauty-facts", "open-pet-food-facts", "open-products-facts", "organic", "plant-based",
    "plant-based-foods", "plant-based-foods-and-beverages", "refrigerated-foods", "specific-products", "undefined",
    "unknown", "vegan-products",
)

/**
 * The last category is the most specific one, but contributors' own words come after the official categories. Official
 * ones are lower-case ASCII with hyphens, which most of the others are not. English ones are preferred because an
 * official category only has another language when it is a national speciality.
 */
internal fun usefulCategory(tags: List<String>): String? {
    val official = tags.filter { it.matches(categoryTag) && it.substringAfter(':') !in tooBroad }
    return official.lastOrNull { it.startsWith("en:") } ?: official.lastOrNull()
}

private fun ProductEntity.toResult() = ProductResult.Found(toFacts(), fetchedAtMillis, fromCache = true)

private fun ProductEntity.toFacts() = ProductFacts(
    barcode = scannedCode, name = name, brand = brand, quantityText = quantityText, ingredientsText = ingredientsText,
    ingredientsLanguage = ingredientsLanguage, allergenTags = allergenTags.toSet(), tracesTags = tracesTags.toSet(),
    analysisTags = analysisTags.toSet(), labelTags = labelTags.toSet(), categoryTags = categoryTags,
)

private fun ProductFacts.toEntity(cacheKey: String, now: Long) = ProductEntity(
    barcode = cacheKey, scannedCode = barcode.orEmpty(), name = name, brand = brand, quantityText = quantityText,
    ingredientsText = ingredientsText, ingredientsLanguage = ingredientsLanguage, allergenTags = allergenTags.toList(),
    tracesTags = tracesTags.toList(), analysisTags = analysisTags.toList(), labelTags = labelTags.toList(),
    categoryTags = categoryTags, fetchedAtMillis = now,
)
