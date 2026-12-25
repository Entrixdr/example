package app.aisle.core.quality

import app.aisle.core.diet.ProductFacts
import java.math.BigDecimal
import java.math.RoundingMode

/** The nutrients worth a word, by published limits. */
internal object HealthReasons {
    private class Limits(
        val sugars: ClosedRange<Double>, val salt: ClosedRange<Double>, val saturatedFat: ClosedRange<Double>,
        val fiber: ClosedRange<Double>, val protein: ClosedRange<Double>, val per: String,
    )

    // Sugar, salt, saturated fat: UK front-of-pack guide, low up to the first number and high above the second.
    // Fiber: EU nutrition claims, "source of" from the first number and "high" from the second.
    // Protein: the EU rule is a share of energy, and energy is not among the facts. These amounts stand in for it: of US foods with
    // 12 g or more, 95% do get 12% of their energy from protein; of those with 20 g or more, 87% get 20%. With 5 to 10 g only 44% do.
    private val FOOD = Limits(5.0..22.5, 0.3..1.5, 1.5..5.0, 3.0..6.0, 12.0..20.0, "per 100 g")
    private val DRINK = Limits(2.5..11.25, 0.3..0.75, 0.75..2.5, 3.0..6.0, 2.5..5.0, "per 100 ml")

    /** EU: protein must give 12% of the energy to be a source and 20% to be high. */
    private const val PROTEIN_SOURCE_SHARE = 0.12
    private const val PROTEIN_HIGH_SHARE = 0.20

    /** Above this many grams of solids in 100 ml, a "drink" is a powder or a concentrate. */
    private const val MOST_SOLIDS_IN_DRINK = 35.0

    /** For the sum: a little over 100 g, because every value on a label is rounded. */
    private const val MOST_IN_100_G = 103.0

    private class Candidate(val reason: HealthReason, val rank: Int, val over: Double)

    /** [isPoorGrade] asks for at least one thing that counts against the product. */
    fun of(facts: ProductFacts, isPoorGrade: Boolean): List<HealthReason> {
        val (sugars, salt, saturatedFat, fiber, protein) = facts.nutrition
        val known = listOfNotNull(sugars, salt, saturatedFat, fiber, protein)
        val solids = known.sum()
        // One impossible value usually means the whole panel was entered per serving or in the wrong unit.
        if (known.any { it !in 0.0..100.0 } || solids > MOST_IN_100_G) return emptyList()

        val categories = facts.categoryTags.map { it.lowercase() }.toSet()
        if (categories.any { it in SALTS } || isWaterOrMineral(facts, categories, solids)) return emptyList()
        val limits = if (isDrink(categories) && solids <= MOST_SOLIDS_IN_DRINK) DRINK else FOOD

        val found = mutableListOf<Candidate>()
        val middling = mutableListOf<Candidate>()
        fun lessIsBetter(value: Double?, limit: ClosedRange<Double>, name: String) {
            if (value == null) return
            val amount = amount(value, limits.per)
            if (value > limit.endInclusive) found += Candidate(HealthReason("High in $name", amount, Leaning.BAD), 0, value / limit.endInclusive)
            else if (value <= limit.start) found += Candidate(HealthReason("Low in $name", amount, Leaning.GOOD), 2, 0.0)
            else middling += Candidate(HealthReason("Contains $name", amount, Leaning.BAD), 0, value / limit.endInclusive)
        }
        fun moreIsBetter(value: Double?, limit: ClosedRange<Double>, name: String, canBeHigh: Boolean = true) {
            if (value == null) return
            val amount = amount(value, limits.per)
            if (value >= limit.endInclusive && canBeHigh) found += Candidate(HealthReason("High in $name", amount, Leaning.GOOD), 1, value / limit.endInclusive)
            else if (value >= limit.start) found += Candidate(HealthReason("Source of $name", amount, Leaning.GOOD), 3, value / limit.start)
        }
        lessIsBetter(sugars, limits.sugars, "sugar")
        lessIsBetter(salt, limits.salt, "salt")
        lessIsBetter(saturatedFat, limits.saturatedFat, "saturated fat")
        moreIsBetter(fiber, limits.fiber, "fiber")
        val share = proteinShare(protein ?: 0.0, sugars, saturatedFat, fiber)
        moreIsBetter(protein.takeIf { share >= PROTEIN_SOURCE_SHARE }, limits.protein, "protein", canBeHigh = share >= PROTEIN_HIGH_SHARE)
        if (isPoorGrade && found.none { it.reason.leaning == Leaning.BAD }) middling.maxByOrNull { it.over }?.let { found += it }

        val isStaple = categories.any { it in STAPLES }
        return found.filter { !isStaple || it.reason.leaning == Leaning.BAD }
            .sortedWith(compareBy<Candidate> { it.rank }.thenByDescending { it.over })
            .map { it.reason }
    }

    /** The most protein's share of the energy can be, given the nutrients that are known. */
    private fun proteinShare(protein: Double, sugars: Double?, saturatedFat: Double?, fiber: Double?): Double {
        val fromProtein = protein * 4
        val known = fromProtein + (sugars ?: 0.0) * 4 + (saturatedFat ?: 0.0) * 9 + (fiber ?: 0.0) * 2
        return if (known > 0) fromProtein / known else 0.0
    }

    private fun isDrink(categories: Set<String>) = categories.any { it in DRINKS } && categories.none { it in DRY_OR_CONCENTRATED }

    /** Water, salt, baking soda: nothing in them is news. */
    private fun isWaterOrMineral(facts: ProductFacts, categories: Set<String>, solids: Double): Boolean {
        val ingredients = facts.ingredientsText?.let(LabelText::normalize).orEmpty().split(NOT_LETTERS).filter { it.isNotEmpty() }
        if (ingredients.isNotEmpty()) return WATER_AND_MINERALS.containsAll(ingredients)
        return solids < 0.5 && "en:waters" in categories && categories.none { "flavo" in it || "sweetened" in it }
    }

    /** Two digits is as much as anyone reads at a shelf. */
    private fun amount(value: Double, per: String): String {
        val text = when {
            value == 0.0 -> "0"
            value < 0.01 -> "under 0.01"
            else -> BigDecimal(value).setScale(if (value >= 10) 0 else if (value >= 0.1) 1 else 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        }
        return "$text g $per"
    }

    /** Not "en:plant-based-foods-and-beverages", which holds bread and beans as well. */
    private val DRINKS = setOf("en:beverages", "en:milks", "en:dairy-drinks", "en:plant-based-milk-alternatives", "en:waters")

    private val DRY_OR_CONCENTRATED = setOf(
        "en:dehydrated-beverages", "en:dried-products", "en:dried-products-to-be-rehydrated", "en:instant-beverages", "en:beverage-preparations",
        "en:syrups", "en:tea-bags", "en:teas-in-tea-bags", "en:tea-leaves", "en:coffee-beans", "en:ground-coffees", "en:instant-coffees", "en:coffee-pods",
        "en:cocoa-and-chocolate-powders", "en:milk-powders", "en:evaporated-milks", "en:condensed-milks", "en:creamer", "en:creamers",
    )

    private val SALTS = setOf("en:salts", "en:sea-salts", "en:table-salts", "en:iodised-salts", "en:salt-substitutes", "en:baking-soda", "en:baking-powders")

    /** Used by the spoonful or bought for one nutrient, so "low in salt" on sugar would be noise. */
    private val STAPLES = setOf(
        "en:fats", "en:vegetable-oils", "en:olive-oils", "en:butters", "en:spreadable-fats", "en:sweeteners", "en:sugars", "en:honeys", "en:syrups",
        "en:vinegars", "en:spices", "en:spice-mixes", "en:seasonings", "en:aromatic-herbs", "en:dried-herbs", "en:tea-bags", "en:teas-in-tea-bags", "en:tea-leaves",
        "en:coffee-beans", "en:ground-coffees", "en:instant-coffees", "en:food-additives", "en:thickeners", "en:yeasts", "en:vanilla-extracts",
        "en:food-colorings", "en:extracts",
    )

    private val NOT_LETTERS = Regex("""[^\p{L}]+""")
    private val WATER_AND_MINERALS = (
        "water purified spring mineral minerals natural carbonated sparkling artesian filtered distilled deionized drinking still sodium potassium " +
            "calcium magnesium sulfate chloride bicarbonate fluoride salt added for taste a negligible amount of and carbon dioxide ozonated reverse " +
            "osmosis by with"
        ).split(' ').toSet()
}
