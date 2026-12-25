package app.aisle.data

import android.database.sqlite.SQLiteException
import android.util.Log
import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import app.aisle.data.builtin.BuiltInProducts
import app.aisle.data.db.ProductDao
import app.aisle.data.db.ProductEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

internal class OpenFoodFactsRepository(
    private val dao: ProductDao,
    private val client: OpenFoodFactsClient,
    private val builtIn: BuiltInProducts,
    private val clock: () -> Long,
) : ProductRepository, ProductsOnPhone {
    override suspend fun lookup(barcode: String): ProductResult {
        val readings = Barcode.readings(barcode)
        if (readings.any { it.isPrintedInShop }) return ProductResult.PackedInShop
        val cached = readings.firstNotNullOfOrNull { stored(it.cacheKey) }
        if (cached != null && cached.isFresh()) return cached.toResult()
        var hasRoom = true
        readings.firstNotNullOfOrNull { reading ->
            unlessItFails {
                try {
                    builtIn.find(reading.cacheKey)
                } catch (e: IOException) {
                    hasRoom = false
                    throw e
                }
            }
        }?.let { return ProductResult.Found(it, BuiltInProducts.AS_OF_MILLIS, fromCache = true) }
        for (reading in readings.sortedByDescending { it.cacheKey == cached?.barcode }) {
            when (val fetched = client.product(reading.code)) {
                is Fetched.Ok -> {
                    val now = clock()
                    unlessItFails { dao.save(fetched.facts.toEntity(reading.cacheKey, now)) }
                    return ProductResult.Found(fetched.facts, now, fromCache = false)
                }
                Fetched.Missing -> unlessItFails { dao.delete(reading.cacheKey) }
                is Fetched.Failed -> return cached?.toResult()
                    ?: ProductResult.Failed(if (hasRoom || fetched.reason != FailReason.OFFLINE) fetched.reason else FailReason.NO_ROOM)
            }
        }
        return ProductResult.NotFound
    }

    override suspend fun find(barcode: String): ProductFacts? {
        val readings = Barcode.readings(barcode)
        if (readings.any { it.isPrintedInShop }) return null
        val cached = readings.firstNotNullOfOrNull { stored(it.cacheKey) }
        if (cached != null && cached.isFresh()) return cached.toFacts()
        return readings.firstNotNullOfOrNull { shipped(it.cacheKey) } ?: cached?.toFacts()
    }

    private suspend fun stored(cacheKey: String): ProductEntity? = unlessItFails { dao.product(cacheKey) }

    private suspend fun shipped(cacheKey: String): ProductFacts? = unlessItFails { builtIn.find(cacheKey) }

    private fun ProductEntity.isFresh() = clock() - fetchedAtMillis in 0 until FRESH_MILLIS

    override suspend fun swapCandidates(facts: ProductFacts, suits: (ProductFacts) -> Boolean): List<ProductFacts> {
        val tags = usefulCategories(facts.categoryTags)
        val self = facts.barcode?.let(Barcode::readings).orEmpty().map { it.cacheKey }
        // As in a lookup, so that the page of a swap says what the swap was offered for.
        val cached = unlessItFails { dao.sharing(tags, except = self, limit = MAX_SWAPS) }.orEmpty()
            .map { (if (it.isFresh()) null else shipped(it.barcode)) ?: it.toFacts() }
        val shipped = unlessItFails { builtIn.similarTo(facts.copy(categoryTags = tags), MOST_LOOKED_AT) }.orEmpty()
        return withContext(Dispatchers.Default) {
            val found = mutableListOf<ProductFacts>()
            (cached + shipped)
                .distinctBy { p -> p.barcode?.let(Barcode::readings)?.firstOrNull()?.cacheKey ?: p.barcode }
                .filter { p -> p.barcode?.let(Barcode::readings).orEmpty().none { it.cacheKey in self } }
                .take(MOST_LOOKED_AT)
                .forEachIndexed { looked, product ->
                    ensureActive()
                    if ((looked < cached.size + MAX_SWAPS || found.size < ENOUGH_SWAPS) && suits(product)) found += product
                }
            found.sortedByDescending { p -> p.categoryTags.toSet().count { it in tags } }
        }
    }

    private companion object {
        const val FRESH_MILLIS = 30L * 24 * 60 * 60 * 1000
        const val MAX_SWAPS = 40
        const val ENOUGH_SWAPS = 5
        const val MOST_LOOKED_AT = 300
    }
}

/** On a full phone, or when what it stored is damaged, there can still be an answer from somewhere else. */
private suspend fun <T : Any> unlessItFails(work: suspend () -> T?): T? = try {
    work()
} catch (e: IOException) {
    null.also { Log.w("Aisle", "The products on the phone could not be used", e) }
} catch (e: SQLiteException) {
    null.also { Log.w("Aisle", "The products on the phone could not be used", e) }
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

internal fun ProductEntity.toFacts() = ProductFacts(
    barcode = listedCode, name = name, brand = brand, quantityText = quantityText, ingredientsText = ingredientsText,
    ingredientsLanguage = ingredientsLanguage, allergenTags = allergenTags.toSet(), tracesTags = tracesTags.toSet(),
    analysisTags = analysisTags.toSet(), labelTags = labelTags.toSet(), categoryTags = categoryTags,
    nutriScore = nutriScore?.singleOrNull(), novaGroup = novaGroup, additiveTags = additiveTags.toSet(),
    nutrition = Nutrition(sugars, salt, saturatedFat, fiber, protein),
)

internal fun ProductFacts.toEntity(cacheKey: String, now: Long) = ProductEntity(
    barcode = cacheKey, listedCode = barcode.orEmpty(), name = name, brand = brand, quantityText = quantityText,
    ingredientsText = ingredientsText, ingredientsLanguage = ingredientsLanguage, allergenTags = allergenTags.toList(),
    tracesTags = tracesTags.toList(), analysisTags = analysisTags.toList(), labelTags = labelTags.toList(),
    categoryTags = categoryTags, nutriScore = nutriScore?.toString(), novaGroup = novaGroup,
    additiveTags = additiveTags.toList(), sugars = nutrition.sugars, salt = nutrition.salt,
    saturatedFat = nutrition.saturatedFat, fiber = nutrition.fiber, protein = nutrition.protein, fetchedAtMillis = now,
)
