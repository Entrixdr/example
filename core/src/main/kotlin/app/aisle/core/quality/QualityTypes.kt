package app.aisle.core.quality

import app.aisle.core.diet.DietReport
import app.aisle.core.diet.ProductFacts

enum class HealthGrade(val letter: Char, val label: String) {
    A('A', "best"), B('B', "good"), C('C', "middling"), D('D', "poor"), E('E', "worst"),
}

enum class Leaning { GOOD, BAD }

/** One thing behind a health grade, ready to show: "High in sugar", "42 g per 100 g". */
data class HealthReason(val text: String, val amount: String, val leaning: Leaning)

data class HealthRating(
    /** Null means it can't be rated; [missing] says why. */
    val grade: HealthGrade?,
    /** Most important first. May be present without a grade. */
    val reasons: List<HealthReason>,
    val missing: String?,
)

enum class ProcessingLevel(val number: Int, val label: String) {
    NOT_PROCESSED(1, "Not processed"),
    KITCHEN_INGREDIENT(2, "Kitchen ingredient"),
    PROCESSED(3, "Processed"),
    HIGHLY_PROCESSED(4, "Highly processed"),
}

/** [purpose] is plain words: "artificial colour", "sharpens taste", "keeps it from separating". */
data class Additive(val name: String, val purpose: String, val isArtificial: Boolean)

data class ArtificialRating(
    /** Null means it can't be rated; [missing] says why. */
    val level: ProcessingLevel?,
    /** True when the level comes from words in the ingredients because the data has no NOVA group. */
    val estimated: Boolean,
    /** Artificial ones first. */
    val additives: List<Additive>,
    val missing: String?,
) {
    val artificialCount: Int get() = additives.count { it.isArtificial }
}

data class ProductRating(val health: HealthRating, val artificial: ArtificialRating)

enum class RankBy { HEALTHIEST, LEAST_ARTIFICIAL }

/** A product with everything needed to rank and show it. [diet] is null when no diet is set up. */
data class RatedProduct(val facts: ProductFacts, val rating: ProductRating, val diet: DietReport?)
