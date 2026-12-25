package app.aisle.core.diet

/**
 * Compares a product with what someone avoids. A match is only ever dropped for what it says itself, never because of a "free from" label.
 * The one exception is [Lexicons.glycerides], which nearly always come from plants and which no list says the source of.
 */
object DietChecker {
    fun check(profile: DietProfile, facts: ProductFacts): DietReport {
        val sources = Sources(facts)
        val findings = concerns(profile).map(sources::judge).sortedByDescending { it.verdict }
        return DietReport(findings.maxOfOrNull { it.verdict } ?: Verdict.UNKNOWN, findings)
    }

    private fun concerns(profile: DietProfile): List<Concern> =
        profile.allergens.sorted().map(Concern::ForAllergen) +
            profile.diets.sorted().map(Concern::ForDiet) +
            profile.avoidWords.map { it.trim() }.filter { tokenize(it).isNotEmpty() }.distinctBy(::normalizeWord).map(Concern::ForWord)
}

private class Sources(private val facts: ProductFacts) {
    private class Tag(raw: String) {
        val language: String? = raw.substringBefore(':', "").trim().lowercase().ifEmpty { null }
        val words: String = raw.substringAfter(':').replace('-', ' ').trim().lowercase()
        val text = IngredientsText(words, language ?: "en", photo = false)

        /** English entries that are not an allergen, such as "en:corn", are noise. In other languages they may be one the checker lacks. */
        val isUnreadable: Boolean get() = language != null && language != "en" && words.isNotEmpty() && text.find(Lexicons.allergens) == null
    }

    private val ingredients = facts.ingredientsText?.takeIf { it.isNotBlank() }
        ?.let { IngredientsText(it, facts.ingredientsLanguage, photo = facts.source == FactsSource.LABEL_PHOTO) }
    private val allergens = facts.allergenTags.map(::Tag)
    private val traces = facts.tracesTags.map(::Tag)
    private val analysis = facts.analysisTags.map { it.substringAfter(':').lowercase() }.toSet()
    private val labels = facts.labelTags.map { it.substringAfter(':').lowercase() }.toSet()
    private val name by lazy(LazyThreadSafetyMode.NONE) { IngredientsText(facts.name, "en", photo = false) }
    private val isVegetarian by lazy(LazyThreadSafetyMode.NONE) {
        // The analysis is of the listed ingredients, which a photo can contradict.
        val marks = if (facts.source == FactsSource.LABEL_PHOTO) labels else analysis + labels
        marks.any { it == "vegan" || it == "vegetarian" } || ingredients?.isSuitableForVegetarians == true
    }

    /** Some records stop after one ingredient: "wheat flour" for biscuits. A food named after its ingredient, such as rice cakes, needs no more. */
    private val isOnlyAPart by lazy(LazyThreadSafetyMode.NONE) {
        val only = ingredients?.onlyIngredient.orEmpty()
        if (only.isEmpty() || name.singulars.any { it in only }) return@lazy false
        val kinds = name.singulars + facts.categoryTags.flatMap { singulars(it.lowercase().split(':', '-', ' ').last()) }
        only.any { it in Vocabulary.additions } || kinds.any { it in Vocabulary.takesSeveral }
    }

    private fun lexicons(diet: Diet): List<Lexicon> = if (isVegetarian) Lexicons.of(diet) - Lexicons.glycerides else Lexicons.of(diet)

    fun judge(concern: Concern): Finding {
        val hits = when (concern) {
            is Concern.ForAllergen -> named(concern) { it.find(listOf(Lexicons.of(concern.allergen))) }
            is Concern.ForDiet -> named(concern) { it.find(lexicons(concern.diet)) } + listOfNotNull(analysed(concern))
            is Concern.ForWord -> tokenize(cleanText(concern.word)).let { phrase -> named(concern) { it.findPhrase(phrase) } }
        }
        return hits.maxByOrNull { it.verdict } ?: nothingFound(concern)
    }

    private fun named(concern: Concern, find: (IngredientsText) -> TextHit?): List<Finding> = buildList {
        ingredients?.let(find)?.let { add(Finding(concern, it.verdict, it.evidence, EvidenceSource.INGREDIENTS)) }
        for (tag in allergens) find(tag.text)?.let {
            add(Finding(concern, it.verdict, "${tag.words} listed as an allergen", EvidenceSource.ALLERGEN_FIELD))
        }
        for (tag in traces) find(tag.text)?.let {
            add(Finding(concern, Verdict.MAY_CONTAIN, "traces of ${tag.words} listed", EvidenceSource.TRACES_FIELD))
        }
    }

    private fun analysed(concern: Concern.ForDiet): Finding? {
        val name = concern.diet.label
        val excluded = if (concern.diet == Diet.VEGAN) listOf("non-vegan", "non-vegetarian") else listOf("non-vegetarian")
        val doubtful = if (concern.diet == Diet.VEGAN) listOf("maybe-vegan", "maybe-vegetarian") else listOf("maybe-vegetarian")
        return when {
            excluded.any { it in analysis } -> Finding(concern, Verdict.CONFLICT, "listed as not $name", EvidenceSource.ANALYSIS)
            doubtful.any { it in analysis } -> Finding(concern, Verdict.MAY_CONTAIN, "listed as possibly not $name", EvidenceSource.ANALYSIS)
            else -> null
        }
    }

    /** A record can hold the list of another product, or only a part of its own. */
    private fun isOnlyInName(allergen: Allergen): Boolean {
        if (name.find(listOf(if (allergen == Allergen.MILK) Lexicons.dairyProducts else Lexicons.of(allergen)))?.verdict != Verdict.CONFLICT) return false
        fun names(text: IngredientsText?, vararg words: String) = words.any { text?.findPhrase(tokenize(it)) != null }
        // Labels are often filled in from the list, so they only count when that is the list of a plant version.
        fun isPlantVersion() = names(name, "vegan", "plant", "alternative", "not milk", "not cheese", "not butter", "free from", "freefrom", "dairy free", "milk free") ||
            "vegan" in labels && names(ingredients, "coconut", "soya", "oat", "almond", "cashew", "hemp", "rapeseed oil", "sunflower oil")
        fun isSweet() = names(ingredients, "gelatine", "gelatin") && names(ingredients, "glucose syrup")
        return when (allergen) {
            Allergen.MILK -> !isPlantVersion()
            // Easter eggs, Graham's dairy, foam shrimps, prawn cocktail crisps, and "Crunchy Nut" made with peanuts.
            Allergen.EGGS -> !isPlantVersion() && !(names(name, "egg") && names(ingredients, "cocoa", "chocolate"))
            Allergen.GLUTEN -> !names(name, "gluten", "gluten free", "graham")
            Allergen.FISH -> !isSweet()
            Allergen.CRUSTACEANS -> !isSweet() && ingredients?.isCrisps != true && !names(ingredients, "prawn", "shrimp", "scampi")
            Allergen.TREE_NUTS -> names(name, "mixed nuts") || !(name.hasOnlyPlainNuts && ingredients?.find(listOf(Lexicons.peanuts)) != null)
            else -> true
        }
    }

    private fun nothingFound(concern: Concern): Finding {
        val unreadable = if (concern is Concern.ForWord) null else (allergens + traces).firstOrNull { it.isUnreadable }
        val missing = when {
            ingredients == null -> IngredientsText.NO_LIST
            ingredients.problem != null -> ingredients.problem
            isOnlyAPart -> IngredientsText.SINGLE
            concern is Concern.ForAllergen -> ingredients.unclearWord(listOf(Lexicons.of(concern.allergen)))
            concern is Concern.ForDiet -> ingredients.unclearWord(Lexicons.of(concern.diet))
            else -> null
        } ?: when {
            unreadable != null -> "An allergen entry could not be read: ${unreadable.words}"
            concern is Concern.ForAllergen && ingredients?.warnsOfUnnamed == true -> "Other allergens are warned of but not named"
            concern is Concern.ForAllergen && isOnlyInName(concern.allergen) -> "The name suggests ${concern.label} but the ingredients do not"
            else -> null
        }
        return if (missing != null) Finding(concern, Verdict.UNKNOWN, missing, EvidenceSource.MISSING_DATA)
        else Finding(concern, Verdict.NOTHING_FOUND, "", EvidenceSource.INGREDIENTS)
    }
}
