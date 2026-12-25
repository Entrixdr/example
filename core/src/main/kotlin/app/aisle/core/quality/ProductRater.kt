package app.aisle.core.quality

import app.aisle.core.diet.ProductFacts

object ProductRater {
    private const val NOT_ENOUGH = "Not enough data to rate this"

    /** Not "parfum", which is also French for the flavour of an ice cream. */
    private val NOT_FOOD = Regex(
        """\b(?:laureth|cetearyl|cetyl alcohol|cocamidopropyl|phenoxyethanol|methylisothiazolinone|cyclopentasiloxane|alcohol denat|alumin\w+ chlorohydrate|paracetamol|acetaminophen|ibuprofen)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun rate(facts: ProductFacts): ProductRating = ProductRating(health(facts), artificial(facts))

    private fun health(facts: ProductFacts): HealthRating {
        val letter = facts.nutriScore?.uppercaseChar()
        val grade = HealthGrade.entries.find { it.letter == letter }
        val reasons = HealthReasons.of(facts, isPoorGrade = grade == HealthGrade.D || grade == HealthGrade.E)
        return HealthRating(grade, reasons, if (grade == null) "No nutrition score for this product" else null)
    }

    private fun artificial(facts: ProductFacts): ArtificialRating {
        // People scan shampoo and cold remedies too, and the data files many of them as highly processed food.
        if (NOT_FOOD.containsMatchIn(facts.ingredientsText.orEmpty())) return ArtificialRating(null, false, emptyList(), NOT_ENOUGH)
        val scan = facts.ingredientsText?.takeIf { it.isNotBlank() && isEnglishOrUnknown(facts.ingredientsLanguage) }?.let(::IngredientScan)
        val tagged = facts.additiveTags.mapNotNull(Additives::rowForTag).filterNot { it.key in scan?.leftOutKeys.orEmpty() || isGuessedCaramel(it, scan) }
        val rows = IngredientScan.withoutGeneralNames((scan?.rows.orEmpty() + tagged).distinctBy { it.key })
        val published = ProcessingLevel.entries.find { it.number == facts.novaGroup }
        val named = scan?.rows.orEmpty().map { it.key }
        val level = when {
            scan?.hasFactoryIngredient == true || rows.any { it.factoryOnly } -> ProcessingLevel.HIGHLY_PROCESSED
            published == null -> ProcessingLevel.HIGHLY_PROCESSED.takeIf { scan?.hasCosmeticIngredient == true || rows.any { it.marksHighlyProcessed } }
            // A synthetic preservative in a food listed as unprocessed or as a kitchen staple is a mistake in the data.
            scan?.hasArtificialAdditive == true || rows.any { it.additive.isArtificial && it.key !in named } -> maxOf(published, ProcessingLevel.PROCESSED)
            else -> published
        }
        return ArtificialRating(
            level = level,
            estimated = level != published,
            additives = Additives.inOrder(rows),
            missing = if (level == null) NOT_ENOUGH else null,
        )
    }

    /** Open Food Facts files every "caramel color" under E150a, the plain kind, though cola uses E150d. */
    private fun isGuessedCaramel(row: AdditiveRow, scan: IngredientScan?) =
        row.key == PLAIN_CARAMEL && scan?.rows.orEmpty().any { it.key == CARAMEL_COLOR }

    private fun isEnglishOrUnknown(language: String?) = language.isNullOrBlank() || language.trim().startsWith("en", ignoreCase = true)
}
