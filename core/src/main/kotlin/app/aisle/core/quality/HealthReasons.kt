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
    // Fibre: EU nutrition claims, "source of" from the first number and "high" from the second.
    // Protein: the EU rule is a share of energy, and energy is not among the facts. These amounts stand in for it: of US foods with
    // 12 g or more, 95% do get 12% of their energy from protein; of those with 20 g or more, 87% get 20%. With 5 to 10 g only 44% do.
    private val FOOD = Limits(5.0..22.5, 0.3..1.5, 1.5..5.0, 3.0..6.0, 12.0..20.0, "per 100 g")
    private val DRINK = Limits(2.5..11.25, 0.3..0.75, 0.75..2.5, 3.0..6.0, 2.5..5.0, "per 100 ml")

    /**
     * The same guide also calls a drink high when a serving over 150 ml has more than 13.5 g of sugar, which is why a can of cola
     * carries a red label at 10.6 g per 100 ml. This is that limit for a 250 ml glass. A serving of juice is 150 ml, so it doesn't apply there.
     */
    private val SOFT_DRINK = Limits(2.5..5.4, 0.3..0.75, 0.75..2.5, 3.0..6.0, 2.5..5.0, "per 100 ml")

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
        val label = facts.ingredientsText?.let(LabelText::normalize).orEmpty()
        val (_, _, saturatedFat, fiber, protein) = facts.nutrition
        val sugars = facts.nutrition.sugars.takeUnless { it != null && it < 0.05 && isMostlySugar(label) }
        val salt = facts.nutrition.salt.takeUnless { it != null && it < LEAST_SALT_WHEN_LISTED && LISTED_SALT.containsMatchIn(label) }
        val known = listOfNotNull(sugars, salt, saturatedFat, fiber, protein)
        val solids = known.sum()
        // One impossible value usually means the whole panel was entered per serving or in the wrong unit.
        if (known.any { it !in 0.0..100.0 } || solids > MOST_IN_100_G) return emptyList()

        val categories = facts.categoryTags.map { it.lowercase() }.toSet()
        if (isPlainSalt(categories, salt) || isPlainWaterOrTea(label, categories, solids)) return emptyList()
        val isDrink = isDrink(facts.name, label, categories) && solids <= MOST_SOLIDS_IN_DRINK
        val isJuice = categories.any { it in JUICES } && "en:sweetened-beverages" !in categories
        val limits = if (!isDrink) FOOD else if (isJuice) DRINK else SOFT_DRINK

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
        // Milk is left alone: the sugar in it is its own.
        if (isDrink && categories.none { it in MILKY }) { found += middling; middling.clear() }
        lessIsBetter(salt, limits.salt, "salt")
        lessIsBetter(saturatedFat, limits.saturatedFat, "saturated fat")
        moreIsBetter(fiber, limits.fiber, "fibre")
        val share = proteinShare(protein ?: 0.0, sugars, saturatedFat, fiber)
        moreIsBetter(protein.takeIf { share >= PROTEIN_SOURCE_SHARE }, limits.protein, "protein", canBeHigh = share >= PROTEIN_HIGH_SHARE)
        if (isPoorGrade && found.none { it.reason.leaning == Leaning.BAD }) middling.maxByOrNull { it.over }?.let { found += it }

        val obvious = obviousPraise(categories, isDrink, isEmpty = known.size >= 4 && solids < 0.5)
        val isStaple = categories.any { it in STAPLES }
        return found.filter { it.reason.leaning == Leaning.BAD || (!isStaple && it.reason.text !in obvious) }
            .sortedWith(compareBy<Candidate> { it.rank }.thenByDescending { it.over })
            .map { it.reason }
    }

    /** Praise nobody would thank us for: that ham has no sugar, or cola no salt. */
    private fun obviousPraise(categories: Set<String>, isDrink: Boolean, isEmpty: Boolean): Set<String> = when {
        isDrink -> if (categories.any { it in MILKY }) setOf(LOW_SALT) else setOf(LOW_SALT, LOW_FAT)
        isEmpty || categories.any { it in SWEETS || it in FRUIT } -> setOf(LOW_SALT, LOW_FAT)
        categories.any { it in ANIMAL_FOODS } -> setOf(LOW_SUGAR)
        else -> emptySet()
    }

    /** The most protein's share of the energy can be, given the nutrients that are known. */
    private fun proteinShare(protein: Double, sugars: Double?, saturatedFat: Double?, fiber: Double?): Double {
        val fromProtein = protein * 4
        val known = fromProtein + (sugars ?: 0.0) * 4 + (saturatedFat ?: 0.0) * 9 + (fiber ?: 0.0) * 2
        return if (known > 0) fromProtein / known else 0.0
    }

    private fun isDrink(name: String, label: String, categories: Set<String>): Boolean = when {
        categories.any { it in DRY_OR_CONCENTRATED || it in EATEN_OR_POURED_ON } -> false
        "en:yogurts" in categories -> categories.any { it in DRINKABLE_YOGURTS }
        categories.any { it in DRINKS } -> true
        // Orange squash is often filed under the vegetable.
        "en:squash" in categories -> label.trim().startsWith("water")
        // Many small brands have no category at all, or one somebody typed in.
        categories.size <= 1 -> DRINK_NAME.containsMatchIn(name) && !NOT_A_DRINK_NAME.containsMatchIn(name)
        else -> false
    }

    private fun isPlainSalt(categories: Set<String>, salt: Double?) =
        categories.any { it in RAISING_AGENTS } || (categories.any { it in SALTS } && (salt == null || salt > 90))

    /** The panel says there is none, but the label starts with it. */
    private fun isMostlySugar(label: String) = LISTED_SUGAR.containsMatchIn(label.split(',', '(', ')', ':', '.').filter { it.isNotBlank() }.take(3).joinToString(","))

    /** Nothing in them is news. */
    private fun isPlainWaterOrTea(label: String, categories: Set<String>, solids: Double): Boolean {
        if (solids < 0.5 && categories.any { it in WATERS } && categories.none { "flavo" in it || SWEETENED.containsMatchIn(it) }) return true
        val words = label.split(NOT_LETTERS).filter { it.isNotEmpty() }
        return words.isNotEmpty() && WATER_AND_TEA.containsAll(words)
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

    /**
     * Salt typed in as milligrams reads as a thousandth of what is there, and "low in salt" on sliced bread is wrong where it matters most.
     * Anything with salt added has more than this.
     */
    private const val LEAST_SALT_WHEN_LISTED = 0.02
    private val LISTED_SALT = Regex("""(?<!\bno )(?<!\badded )(?<!\bwithout )(?<!\bzero )\bsalt\b(?! free)""")
    private val LISTED_SUGAR = Regex("""(?<!\bno )(?<!\badded )(?<!\bwithout )(?<!\bzero )\b(?:sugar|corn syrup|glucose syrup|maple syrup|honey)\b(?! free)""")
    private val SWEETENED = Regex("""\bsweetened\b""")

    /** Not "en:plant-based-foods-and-beverages", which holds bread and beans as well. */
    private val DRINKS = setOf("en:beverages", "en:milks", "en:dairy-drinks", "en:plant-based-milk-alternatives", "en:milk-substitutes", "en:waters", "en:fermented-drinks")
    private val WATERS = setOf("en:waters", "en:spring-waters", "en:mineral-waters", "en:natural-mineral-waters")
    private val JUICES = setOf("en:fruit-juices", "en:juices-and-nectars", "en:smoothies", "en:vegetable-juices")
    private val DRINKABLE_YOGURTS = setOf("en:yogurt-drinks", "en:kefir", "en:dairy-drinks", "en:fermented-milk-drinks")
    private val MILKY = setOf("en:milks", "en:dairies", "en:dairy-drinks", "en:plant-based-milk-alternatives", "en:milk-substitutes", "en:dairy-substitutes")

    /** Filed under drinks now and then, but nobody drinks them. */
    private val EATEN_OR_POURED_ON = setOf("en:sauces", "en:condiments", "en:soups", "en:creams", "en:plant-based-creams", "en:coconut-milks-and-creams")

    private const val DRINK_WORDS = "juice|juice drink|lemonade|cola|cordial|smoothie|soft drink|energy drink|(?:oat|soya?|almond|rice|coconut|whole|skimmed) (?:drink|milk)|(?<!butternut )(?<!and )(?<!& )squash"
    private val DRINK_NAME = Regex("""\b(?:$DRINK_WORDS)\b""", RegexOption.IGNORE_CASE)
    private val NOT_A_DRINK_NAME = Regex(
        """\b(?:in (?:\w+ )?juice|powder|lolly|lollies|bottles|bars?|cakes?|bread|roll|sweets?|jelly|gum|chocolate|sauce|soup|yogh?urts?|ice cream|butternut|biscuits?|crisps|popcorn|curry|mix)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val DRY_OR_CONCENTRATED = setOf(
        "en:dehydrated-beverages", "en:dried-products", "en:dried-products-to-be-rehydrated", "en:instant-beverages", "en:beverage-preparations",
        "en:syrups", "en:tea-bags", "en:teas-in-tea-bags", "en:tea-leaves", "en:coffee-beans", "en:ground-coffees", "en:instant-coffees", "en:coffee-pods",
        "en:cocoa-and-chocolate-powders", "en:milk-powders", "en:evaporated-milks", "en:condensed-milks", "en:creamer", "en:creamers",
    )

    private val SALTS = setOf("en:salts", "en:sea-salts", "en:table-salts", "en:iodised-salts", "en:salt-substitutes")
    private val RAISING_AGENTS = setOf("en:baking-soda", "en:baking-powders", "en:bicarbonates-of-soda")
    private val FRUIT = setOf("en:fruits", "en:fresh-fruits", "en:dried-fruits")
    private val SWEETS = setOf("en:confectioneries", "en:candies", "en:jams", "en:fruit-jams")
    private val ANIMAL_FOODS = setOf("en:meats", "en:meats-and-their-products", "en:fishes", "en:fishes-and-their-products", "en:seafood", "en:eggs", "en:cheeses")

    private const val LOW_SUGAR = "Low in sugar"
    private const val LOW_SALT = "Low in salt"
    private const val LOW_FAT = "Low in saturated fat"

    /** Used by the spoonful or bought for one nutrient, so "low in salt" on sugar would be noise. */
    private val STAPLES = setOf(
        "en:fats", "en:vegetable-oils", "en:olive-oils", "en:butters", "en:spreadable-fats", "en:sweeteners", "en:sugars", "en:honeys", "en:syrups",
        "en:vinegars", "en:spices", "en:spice-mixes", "en:seasonings", "en:aromatic-herbs", "en:dried-herbs", "en:teas", "en:tea-bags", "en:teas-in-tea-bags", "en:tea-leaves",
        "en:coffees", "en:coffee-beans", "en:ground-coffees", "en:instant-coffees", "en:food-additives", "en:thickeners", "en:yeasts", "en:vanilla-extracts",
        "en:food-colorings", "en:extracts",
    )

    private val NOT_LETTERS = Regex("""[^\p{L}]+""")
    private val WATER_AND_TEA = (
        "water purified spring mineral minerals natural carbonated sparkling artesian filtered distilled deionized drinking still sodium potassium " +
            "calcium magnesium sulfate chloride bicarbonate fluoride salt added for taste a negligible amount of and carbon dioxide ozonated reverse " +
            "osmosis by with coffee tea pure ground roasted instant black green decaffeinated leaves beans arabica organic"
        ).split(' ').toSet()
}
