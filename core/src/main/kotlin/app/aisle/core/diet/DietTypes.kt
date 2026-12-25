package app.aisle.core.diet

enum class Allergen(val label: String) {
    MILK("milk"), EGGS("eggs"), PEANUTS("peanuts"), TREE_NUTS("tree nuts"), SOY("soya"), GLUTEN("gluten"),
    FISH("fish"), CRUSTACEANS("shellfish"), MOLLUSCS("molluscs"), SESAME("sesame"), MUSTARD("mustard"),
    CELERY("celery"), LUPIN("lupin"), SULPHITES("sulphites"),
}

enum class Diet(val label: String) { VEGAN("vegan"), VEGETARIAN("vegetarian") }

data class DietProfile(
    val allergens: Set<Allergen> = emptySet(),
    val diets: Set<Diet> = emptySet(),
    /** Free-form words the user wants to avoid, as typed. */
    val avoidWords: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = allergens.isEmpty() && diets.isEmpty() && avoidWords.all { it.isBlank() }
}

enum class FactsSource { OPEN_FOOD_FACTS, LABEL_PHOTO }

/** What is known about a product. Tags are Open Food Facts tags such as "en:milk". */
data class ProductFacts(
    val barcode: String?,
    val name: String,
    val brand: String? = null,
    val quantityText: String? = null,
    val ingredientsText: String? = null,
    /** Two-letter language of [ingredientsText], or null when unknown. */
    val ingredientsLanguage: String? = null,
    val allergenTags: Set<String> = emptySet(),
    val tracesTags: Set<String> = emptySet(),
    val analysisTags: Set<String> = emptySet(),
    val labelTags: Set<String> = emptySet(),
    /** Broadest first, as Open Food Facts orders them. */
    val categoryTags: List<String> = emptyList(),
    val source: FactsSource = FactsSource.OPEN_FOOD_FACTS,
    /** Nutri-Score 'a' (best) to 'e' (worst), or null when Open Food Facts has none. */
    val nutriScore: Char? = null,
    /** NOVA processing group 1 to 4, or null. */
    val novaGroup: Int? = null,
    /** Open Food Facts additive tags such as "en:e330". */
    val additiveTags: Set<String> = emptySet(),
    val nutrition: Nutrition = Nutrition(),
)

/** Grams per 100 g or 100 ml, null when unknown. */
data class Nutrition(
    val sugars: Double? = null,
    val salt: Double? = null,
    val saturatedFat: Double? = null,
    val fiber: Double? = null,
    val protein: Double? = null,
)

/** Ordered best to worst so the worst finding is the maximum. There is deliberately no "safe". */
enum class Verdict { NOTHING_FOUND, UNKNOWN, MAY_CONTAIN, CONFLICT }

enum class EvidenceSource { ALLERGEN_FIELD, TRACES_FIELD, INGREDIENTS, ANALYSIS, MISSING_DATA }

/** One thing the user wants to avoid. */
sealed interface Concern {
    val label: String

    data class ForAllergen(val allergen: Allergen) : Concern { override val label get() = allergen.label }
    data class ForDiet(val diet: Diet) : Concern { override val label get() = diet.label }
    data class ForWord(val word: String) : Concern { override val label get() = word }
}

data class Finding(
    val concern: Concern,
    val verdict: Verdict,
    /** The matching text ("skimmed milk powder"), or for UNKNOWN what is missing. Empty for NOTHING_FOUND. */
    val evidence: String,
    val source: EvidenceSource,
)

/** [findings] has exactly one entry per concern in the profile, worst first. */
data class DietReport(val overall: Verdict, val findings: List<Finding>)
