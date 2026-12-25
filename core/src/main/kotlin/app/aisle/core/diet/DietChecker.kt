package app.aisle.core.diet

/** Compares a product with what someone avoids. A match is only ever dropped for what it says itself, never because of a "free from" label. */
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

private class Sources(facts: ProductFacts) {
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

    fun judge(concern: Concern): Finding {
        val hits = when (concern) {
            is Concern.ForAllergen -> named(concern) { it.find(listOf(Lexicons.of(concern.allergen))) }
            is Concern.ForDiet -> named(concern) { it.find(Lexicons.of(concern.diet)) } + listOfNotNull(analysed(concern))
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

    private fun nothingFound(concern: Concern): Finding {
        val unreadable = if (concern is Concern.ForWord) null else (allergens + traces).firstOrNull { it.isUnreadable }
        val missing = when {
            ingredients == null -> IngredientsText.NO_LIST
            ingredients.problem != null -> ingredients.problem
            concern is Concern.ForAllergen -> ingredients.unclearWord(listOf(Lexicons.of(concern.allergen)))
            concern is Concern.ForDiet -> ingredients.unclearWord(Lexicons.of(concern.diet))
            else -> null
        } ?: when {
            unreadable != null -> "An allergen entry could not be read: ${unreadable.words}"
            else -> null
        }
        return if (missing != null) Finding(concern, Verdict.UNKNOWN, missing, EvidenceSource.MISSING_DATA)
        else Finding(concern, Verdict.NOTHING_FOUND, "", EvidenceSource.INGREDIENTS)
    }
}
