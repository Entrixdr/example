package app.aisle.core.trip

import app.aisle.core.trip.Category.*

enum class Category(val label: String) {
    PRODUCE("Produce"), BAKERY("Bakery"), DELI("Deli"), MEAT("Meat"), SEAFOOD("Seafood"), DAIRY("Dairy"), EGGS("Eggs"),
    FROZEN("Frozen"), CANNED("Canned and jarred"), PASTA_RICE("Pasta and rice"), BAKING("Baking"), SPICES("Spices"),
    OILS_SAUCES("Oils and sauces"), BREAKFAST("Breakfast and spreads"), SNACKS("Snacks"), DRINKS("Drinks"),
    ALCOHOL("Alcohol"), HOUSEHOLD("Household"), PERSONAL_CARE("Personal care"), BABY("Baby"), PET("Pet"),
}

/** Guesses the part of the store an English item name belongs to. */
object Categories {
    /**
     * The last noun decides: "milk chocolate" is chocolate, "chicken stock" is stock. When that noun is not in the
     * [CategoryWords], the answer is null even if an earlier word is known, so "milk frother" is not dairy.
     */
    fun of(itemKey: String): Category? {
        val words = itemKey.split(' ').filter { it.isNotEmpty() }
        return if (words.isEmpty()) null else classify(withoutClaims(words))
    }

    private fun classify(words: List<String>): Category? {
        val match = lastKnownPhrase(words)
        if (isForPets(words)) return PET

        val joint = words.indices.firstOrNull { it > 0 && words[it] in CONNECTORS }
        if (joint != null && (match == null || match.start > joint)) return acrossConnector(words, joint)

        for (marker in MARKERS) {
            val at = words.indexOf(marker)
            val partOfName = match != null && match.length > 1 && at in match.start until match.end
            if (at < 0 || partOfName) continue
            return withMarker(marker, words.filterIndexed { i, _ -> i != at })
        }
        return if (match != null && isFlavour(words, match)) flavoured(words, match) else match?.category
    }

    private fun isFlavour(words: List<String>, match: Match): Boolean = match.category != FROZEN &&
        (words[match.end - 1] in FLAVOURS || words.getOrNull(match.end) in FLAVOURED)

    /**
     * "yogurt vanilla" is yogurt; "honey" alone is honey; "strawberry flavored" and "newtons strawberry" could be
     * anything.
     */
    private fun flavoured(words: List<String>, flavour: Match): Category? {
        val singular = words.map(CategoryWords::singular)
        for (i in flavour.start - 1 downTo 0) {
            val pair = if (i > 0) "${singular[i - 1]} ${singular[i]}" else ""
            if (singular[i] in TAKES_FLAVOUR || pair in TAKES_FLAVOUR) {
                return lastKnownPhrase(words.subList(0, i + 1))?.category
            }
        }
        val doubtful = words.getOrNull(flavour.end) in FLAVOURED ||
            flavour.length == 1 && words[flavour.start] in RARELY_BOUGHT_SINGLY &&
            (0 until flavour.start).any { !isDescription(words[it]) && singular[it] !in CategoryWords.phrases }
        return if (doubtful) null else flavour.category
    }

    private fun acrossConnector(words: List<String>, joint: Int): Category? {
        val left = words.subList(0, joint)
        val right = words.subList(joint + 1, words.size)
        return when (words[joint]) {
            "and", "n" -> {
                val kind = classify(right)
                val flavours = (left.last() in FLAVOURS || left.last() == "cookies") && right.size > 1 &&
                    right.first() in FLAVOURS
                if (flavours) kind else kind?.takeIf { it == classify(left) }
            }
            "of" -> when {
                left.last() == "cream" -> CANNED
                left.any { it in CANS } -> withMarker("canned", right)
                else -> classify(right)
            }
            "in" -> {
                val kind = classify(left)
                if (kind == PRODUCE && right.any { it in PRESERVING_LIQUIDS }) CANNED else kind
            }
            else -> classify(left)
        }
    }

    private fun withMarker(marker: String, rest: List<String>): Category? {
        val inner = if (rest.isEmpty()) null else classify(rest)
        return when (marker) {
            "frozen" -> inner.takeIf { it == PET || it in NOT_FOOD } ?: FROZEN
            "canned", "tinned" ->
                inner.takeIf { it == PET || it == DRINKS || it == ALCOHOL || it in NOT_FOOD } ?: CANNED
            "dried" -> when (inner) {
                PRODUCE -> if (rest.any { CategoryWords.singular(it) in CategoryWords.herbs }) SPICES else SNACKS
                CANNED -> PASTA_RICE
                else -> inner
            }
            "deli" -> if (inner == null || inner == MEAT || inner == DAIRY) DELI else inner
            "baby" -> when (inner) {
                null, PRODUCE, MEAT, SEAFOOD, DAIRY -> inner
                else -> BABY
            }
            else -> inner
        }
    }

    private fun isForPets(words: List<String>): Boolean = words.size > 1 && words.indices.any { i ->
        CategoryWords.singular(words[i]) in PETS && words.getOrNull(i - 1) !in SAUSAGE_DOGS
    }

    private class Match(val category: Category, val start: Int, val length: Int) {
        val end get() = start + length
    }

    /** The longest known phrase at the end of [words], looking past sizes and descriptions that trail it. */
    private fun lastKnownPhrase(words: List<String>): Match? {
        val singular = words.map(CategoryWords::singular)
        for (end in words.size downTo 1) {
            for (length in minOf(CategoryWords.LONGEST_PHRASE, end) downTo 1) {
                val start = end - length
                val category = (if (length == 1) CategoryWords.pluralOnly[words[start]] else null)
                    ?: CategoryWords.phrases[singular.subList(start, end).joinToString(" ")]
                if (category != null) return Match(category, start, length)
            }
            if (!isDescription(words[end - 1])) return null
        }
        return null
    }

    private fun isDescription(word: String): Boolean =
        word in DESCRIPTIONS || CategoryWords.singular(word) in DESCRIPTIONS || word.any(Char::isDigit)

    /** Drops "gluten free", "low fat", "free range" and the like, whose nouns say nothing about the item. */
    private fun withoutClaims(words: List<String>): List<String> {
        val kept = ArrayList<String>(words.size)
        var i = 0
        while (i < words.size) {
            val next = words.getOrNull(i + 1)
            when {
                words[i] in FREE_FROM && next == "free" -> i += 2
                words[i] == "free" && next == "range" -> i += 2
                words[i] in AMOUNTS && next in NUTRIENTS -> i += 2
                words[i] == "free" -> i++
                else -> kept += words[i++]
            }
        }
        return kept
    }

    private fun set(words: String): Set<String> = words.split(' ').toSet()

    private val CONNECTORS = set("and n of with without no in for from w made")
    private val MARKERS = listOf("frozen", "canned", "tinned", "deli", "dried", "baby")
    private val NOT_FOOD = setOf(HOUSEHOLD, PERSONAL_CARE, BABY)
    private val CANS = set("can cans tin tins")
    private val PRESERVING_LIQUIDS = set("syrup juice water oil brine")
    private val PETS = set("dog cat puppy kitten kitty pet hamster")
    private val SAUSAGE_DOGS = set("hot corn chili")
    private val FREE_FROM = set(
        "gluten lactose dairy sugar fat nut peanut soy egg wheat grain salt alcohol caffeine cage scent " +
            "fragrance dye cruelty",
    )
    private val AMOUNTS = set("low lower reduced less zero high extra")
    private val NUTRIENTS = set("fat sodium sugar salt carb carbs calorie calories protein fiber fibre")
    private val FLAVOURED = set("flavor flavors flavored flavour flavours flavoured")

    /** Singular only: "strawberry" may be a flavour, "strawberries" are fruit. */
    private val FLAVOURS = set(
        "vanilla chocolate cocoa caramel strawberry raspberry blueberry blackberry berry cherry peach " +
            "mango banana orange lemon lime apple pineapple coconut pumpkin honey maple cinnamon mint " +
            "peppermint ginger almond hazelnut oat oats salt vinegar pepper cheese cheddar cream garlic onion " +
            "herb chive jalapeno chili rosemary basil tomato raisin ranch",
    )

    /** After a name nobody knows, one of these is more often what it tastes of than what it is. */
    private val RARELY_BOUGHT_SINGLY = set(
        "vanilla strawberry raspberry blueberry blackberry berry cherry peach mango orange lemon lime " +
            "pineapple coconut",
    )
    private val TAKES_FLAVOUR = CategoryWords.entries(
        "yogurt, yoghurt, kefir, skyr, creamer, almond milk, oat milk, soy milk, almondmilk, oatmilk, ice " +
            "cream, sorbet, gelato, popsicle, cracker, chip, crisp, goldfish, pretzel, popcorn, granola, cereal, " +
            "oatmeal, muesli, bar, cookie, candy, gum, chocolate, seltzer, sparkling water, soda, lemonade, " +
            "juice, tea, coffee, drink, smoothie, shake, kombucha, sprite, fanta, coke, pepsi, la croix, red " +
            "bull, redbull, monster energy, gatorade, powerade, poppi, olipop, bubly, perrier, chobani, oikos, " +
            "yoplait, english muffin, bagel, biscuit, rice cake, hummus, tuna, pop tart, oat, pringles, doritos, " +
            "cheetos, ritz, triscuit, veggie straw",
    ).toSet()
    private val DESCRIPTIONS = set(
        "large medium small big extra jumbo mini organic fresh whole ripe raw boneless skinless bone skin on " +
            "sliced shredded grated chopped diced crushed minced cubed peeled cooked uncooked seedless unsalted " +
            "salted plain original classic regular natural light lite low fat nonfat skim skimmed semi thick thin " +
            "cut red green yellow white black brown purple blue pink creamy crunchy smooth chunky spicy mild hot " +
            "sour sweet unsweetened sweetened sharp aged flavor flavors flavored flavour flavours flavoured wheat " +
            "grain multigrain bran the old fashioned taste zero max pure pro value family size sized chunk slice " +
            "cube piece tube crumble pack pk packet package bag box can tin jar carton bunch tub case dozen lb oz " +
            "g kg ml l gal gallon quart pint ct count x each cheap best good nice favorite favourite please",
    )
}
