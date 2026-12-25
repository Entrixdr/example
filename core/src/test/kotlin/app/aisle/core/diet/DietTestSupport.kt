package app.aisle.core.diet

import org.junit.Assert.assertEquals

internal fun facts(
    ingredients: String?,
    language: String? = "en",
    allergens: Set<String> = emptySet(),
    traces: Set<String> = emptySet(),
    analysis: Set<String> = emptySet(),
    labels: Set<String> = emptySet(),
    source: FactsSource = FactsSource.OPEN_FOOD_FACTS,
    name: String = "Test",
) = ProductFacts(
    barcode = "1", name = name, ingredientsText = ingredients, ingredientsLanguage = language,
    allergenTags = allergens, tracesTags = traces, analysisTags = analysis, labelTags = labels, source = source,
)

internal fun photo(ingredients: String) =
    ProductFacts(barcode = null, name = "Label", ingredientsText = ingredients, source = FactsSource.LABEL_PHOTO)

internal fun finding(allergen: Allergen, facts: ProductFacts): Finding =
    DietChecker.check(DietProfile(allergens = setOf(allergen)), facts).findings.single()

internal fun finding(diet: Diet, facts: ProductFacts): Finding =
    DietChecker.check(DietProfile(diets = setOf(diet)), facts).findings.single()

internal fun findingForWord(word: String, facts: ProductFacts): Finding =
    DietChecker.check(DietProfile(avoidWords = setOf(word)), facts).findings.single()

/** Checks each phrase inside an otherwise harmless, complete list. */
internal fun assertEach(allergen: Allergen, expected: Verdict, vararg phrases: String) =
    assertAll(expected, phrases) { finding(allergen, facts("Water, sugar, $it, salt")) }

internal fun assertEach(diet: Diet, expected: Verdict, vararg phrases: String) =
    assertAll(expected, phrases) { finding(diet, facts("Water, sugar, $it, salt")) }

private fun assertAll(expected: Verdict, phrases: Array<out String>, check: (String) -> Finding) {
    val wrong = phrases.map { it to check(it) }.filter { it.second.verdict != expected }
    assertEquals("expected $expected", emptyList<String>(), wrong.map { "${it.first} -> ${it.second.verdict} (${it.second.evidence})" })
}
