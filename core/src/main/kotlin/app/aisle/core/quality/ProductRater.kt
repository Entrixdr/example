package app.aisle.core.quality

import app.aisle.core.diet.ProductFacts

object ProductRater {
    fun rate(facts: ProductFacts): ProductRating = ProductRating(health(facts), artificial(facts))

    private fun health(facts: ProductFacts): HealthRating {
        val letter = facts.nutriScore?.uppercaseChar()
        val grade = HealthGrade.entries.find { it.letter == letter }
        val reasons = HealthReasons.of(facts, isPoorGrade = grade == HealthGrade.D || grade == HealthGrade.E)
        return HealthRating(grade, reasons, if (grade == null) "No nutrition score for this product" else null)
    }

    private fun artificial(facts: ProductFacts): ArtificialRating {
        val scan = facts.ingredientsText?.takeIf { it.isNotBlank() && isEnglishOrUnknown(facts.ingredientsLanguage) }?.let(::IngredientScan)
        val rows = IngredientScan.withoutGeneralNames(
            (scan?.rows.orEmpty() + facts.additiveTags.mapNotNull(Additives::rowForTag)).distinctBy { it.key },
        )
        val published = ProcessingLevel.entries.find { it.number == facts.novaGroup }
        val isFactoryMade = scan?.hasFactoryIngredient == true || rows.any { it.factoryOnly }
        val level = if (isFactoryMade) ProcessingLevel.HIGHLY_PROCESSED else published
        return ArtificialRating(
            level = level,
            estimated = level != published,
            additives = Additives.inOrder(rows),
            missing = if (level == null) "Not enough data to rate this" else null,
        )
    }

    private fun isEnglishOrUnknown(language: String?) = language.isNullOrBlank() || language.trim().startsWith("en", ignoreCase = true)
}
