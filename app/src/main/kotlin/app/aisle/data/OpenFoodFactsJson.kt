package app.aisle.data

import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Reads Open Food Facts replies, where any field can be missing, null, empty or of another type. */
internal object OpenFoodFactsJson {
    const val FIELDS = "code,product_name,product_name_en,brands,quantity,ingredients_text,ingredients_text_en," +
        "ingredients_lc,lang,allergens_tags,traces_tags,ingredients_analysis_tags,labels_tags,categories_tags," +
        "nutriscore_grade,nova_group,additives_tags,nutriments"

    private val json = Json { isLenient = true }

    /** Null when [body] is not a product reply at all. */
    fun product(body: String, barcode: String): Fetched? {
        val root = parse(body) ?: return null
        val product = root["product"] as? JsonObject
        val status = root.text("status")
        return when {
            status != "0" && !product.isNullOrEmpty() -> Fetched.Ok(facts(product, barcode))
            status != null -> Fetched.Missing
            else -> null
        }
    }

    private fun parse(body: String): JsonObject? = try {
        json.parseToJsonElement(body) as? JsonObject
    } catch (_: SerializationException) {
        null
    }

    private fun facts(p: JsonObject, barcode: String): ProductFacts {
        val brand = p.text("brands")
        val english = p.text("ingredients_text_en")
        val ingredients = english ?: p.text("ingredients_text")
        return ProductFacts(
            barcode = barcode,
            name = p.text("product_name_en") ?: p.text("product_name") ?: brand.orEmpty(),
            brand = brand,
            quantityText = p.text("quantity"),
            ingredientsText = ingredients?.let(::withoutAllergenMarks),
            ingredientsLanguage = when {
                english != null -> "en"
                ingredients != null -> p.language("ingredients_lc") ?: p.language("lang")
                else -> null
            },
            allergenTags = p.tags("allergens_tags").toSet(),
            tracesTags = p.tags("traces_tags").toSet(),
            analysisTags = p.tags("ingredients_analysis_tags").toSet(),
            labelTags = p.tags("labels_tags").toSet(),
            categoryTags = p.tags("categories_tags"),
            nutriScore = p.text("nutriscore_grade")?.lowercase()?.singleOrNull()?.takeIf { it in 'a'..'e' },
            novaGroup = p.text("nova_group")?.toDoubleOrNull()?.toInt()?.takeIf { it in 1..4 },
            additiveTags = p.tags("additives_tags").toSet(),
            nutrition = nutrition(p["nutriments"] as? JsonObject),
        )
    }

    private fun nutrition(n: JsonObject?): Nutrition {
        /** More than 100 g in 100 g is a typing mistake by whoever entered it. */
        fun grams(name: String) = n?.text("${name}_100g")?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
        return Nutrition(grams("sugars"), grams("salt"), grams("saturated-fat"), grams("fiber"), grams("proteins"))
    }

    /**
     * Allergens are often marked as `_milk_`. An underscore counts as part of the word when matching whole words, so
     * the marks would hide exactly the words that matter.
     */
    private fun withoutAllergenMarks(text: String): String =
        text.replace(Regex("(?<=[\\p{L}\\p{N}])_+(?=[\\p{L}\\p{N}])"), " ").replace("_", "")

    /** Half a surrogate pair or a zero character would come back from the database as other text. */
    private val unstorable = Regex("[\\p{Cs}\\x00]")

    private fun JsonElement?.string(): String? =
        (this as? JsonPrimitive)?.contentOrNull?.replace(unstorable, "")?.trim()?.ifEmpty { null }

    private fun JsonObject.text(key: String): String? = when (val v = this[key]) {
        is JsonArray -> v.mapNotNull { it.string() }.joinToString(", ").ifEmpty { null }
        else -> v.string()
    }

    private fun JsonObject.tags(key: String): List<String> = when (val v = this[key]) {
        is JsonArray -> v.mapNotNull { it.string() }
        else -> v.string()?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
    }

    /** "xx" is how Open Food Facts writes an unknown language. */
    private fun JsonObject.language(key: String): String? =
        text(key)?.lowercase()?.takeIf { it.matches(Regex("[a-z]{2}")) && it != "xx" }
}
