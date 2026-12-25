package app.aisle.ui.check

import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Concern
import app.aisle.core.diet.DietReport
import app.aisle.core.diet.EvidenceSource
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.Finding
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.Verdict
import app.aisle.core.diet.withoutWebCode
import app.aisle.core.quality.ArtificialRating
import app.aisle.core.quality.HealthRating
import app.aisle.data.Barcode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A diet report in words: the worst finding as the headline, and every other one on a line of its own. */
internal data class DietWords(val verdict: Verdict, val headline: String, val detail: String, val others: List<DietLine>)

internal data class DietLine(val verdict: Verdict, val headline: String, val detail: String = "")

internal const val NOTHING_FOUND = "Nothing found, check the label"
internal const val CANNOT_TELL = "Can’t tell"

internal fun DietReport.inWords(): DietWords {
    val worst = findings.firstOrNull() ?: return DietWords(Verdict.UNKNOWN, CANNOT_TELL, "", emptyList())
    val named = findings.filter { it.verdict >= Verdict.MAY_CONTAIN }
    // One reason usually stands in the way of every answer, so it is given once.
    val unknown = findings.filter { it.verdict == Verdict.UNKNOWN }.groupBy { it.evidence }
    val clear = findings.filter { it.verdict == Verdict.NOTHING_FOUND }
    fun lines(skipUnknown: String? = null) = named.drop(1).map { DietLine(it.verdict, it.headline(), it.detail()) } +
        unknown.filterKeys { it != skipUnknown }.map { (missing, of) ->
            DietLine(Verdict.UNKNOWN, "$CANNOT_TELL about ${of.concerns("or")}", missing.asSentence())
        }
    val nothingElse = if (clear.isEmpty()) emptyList() else listOf(DietLine(Verdict.NOTHING_FOUND, "Nothing found about ${clear.lookedFor("or")}"))
    return when (worst.verdict) {
        Verdict.CONFLICT, Verdict.MAY_CONTAIN -> DietWords(worst.verdict, worst.headline(), worst.detail(), lines() + nothingElse)
        Verdict.UNKNOWN -> DietWords(
            worst.verdict, CANNOT_TELL,
            "${worst.evidence.trimEnd('.')}, so Aisle can’t check for ${unknown.getValue(worst.evidence).concerns("or")}.",
            lines(skipUnknown = worst.evidence) + nothingElse,
        )
        Verdict.NOTHING_FOUND -> DietWords(worst.verdict, NOTHING_FOUND, "Aisle looked for ${clear.lookedFor("and")}.", emptyList())
    }
}

/** For a row in a list: "Contains milk and eggs. May contain nuts. Not vegan". */
internal fun DietReport.inShort(): String {
    if (overall == Verdict.UNKNOWN) return CANNOT_TELL
    val notLookedFor = "Not checked for peanuts".takeIf { findings.leaveOutPeanuts() }
    if (overall == Verdict.NOTHING_FOUND) return listOfNotNull(NOTHING_FOUND, notLookedFor).joinToString(". ")
    val (diets, things) = findings.filter { it.verdict >= Verdict.MAY_CONTAIN }.partition { it.concern is Concern.ForDiet }
    fun all(start: String, verdict: Verdict) =
        things.filter { it.verdict == verdict }.takeIf { it.isNotEmpty() }?.let { "$start ${it.map { f -> f.concern.label }.joined("and")}" }
    val unknown = findings.filter { it.verdict == Verdict.UNKNOWN }
    val open = if (unknown.size > MOST_NAMED) "${unknown.size} others" else unknown.concerns("or")
    return (
        listOfNotNull(all("Contains", Verdict.CONFLICT), all("May contain", Verdict.MAY_CONTAIN)) + diets.map { it.headline() } +
            listOfNotNull("$CANNOT_TELL about $open".takeIf { unknown.isNotEmpty() }, notLookedFor)
        ).joinToString(". ")
}

private const val MOST_NAMED = 3

private fun Finding.headline(): String {
    val isDiet = concern is Concern.ForDiet
    return when (verdict) {
        Verdict.CONFLICT -> if (isDiet) "Not ${concern.label}" else "Contains ${concern.label}"
        Verdict.MAY_CONTAIN -> if (isDiet) "May not be ${concern.label}" else "May contain ${concern.label}"
        Verdict.UNKNOWN -> CANNOT_TELL
        Verdict.NOTHING_FOUND -> NOTHING_FOUND
    }
}

/** Words from the packet are quoted, the rest is Aisle's own. */
private fun Finding.detail(): String = when (source) {
    EvidenceSource.INGREDIENTS -> if ('"' in evidence) "$evidence, in the ingredients" else "“$evidence” in the ingredients"
    else -> evidence.replaceFirstChar { it.titlecase(Locale.UK) }
}

private fun List<Finding>.concerns(last: String): String = map { it.concern.inWords }.joined(last)

private fun List<Finding>.lookedFor(last: String): String {
    val onlyTreeNuts = leaveOutPeanuts()
    return map { if (onlyTreeNuts && it.concern == Concern.ForAllergen(Allergen.TREE_NUTS)) "nuts (not peanuts)" else it.concern.inWords }.joined(last)
}

/** People also call peanuts nuts, so finding no nuts must not sound as if there were no peanuts. */
private fun List<Finding>.leaveOutPeanuts() =
    any { it.concern == Concern.ForAllergen(Allergen.TREE_NUTS) && it.verdict == Verdict.NOTHING_FOUND } && none { it.concern.isPeanuts }

private val Concern.isPeanuts: Boolean
    get() = this == Concern.ForAllergen(Allergen.PEANUTS) || this is Concern.ForWord && word.lowercase().removeSuffix("s") == "peanut"

private val Concern.inWords: String get() = if (this is Concern.ForDiet) "anything not $label" else label

private fun List<String>.joined(last: String): String =
    if (size < 2) joinToString() else dropLast(1).joinToString() + " $last " + last()

private fun String.asSentence() = if (isEmpty() || last() in ".…") this else "$this."

internal const val CANNOT_RATE = "Can’t rate"

/** "D, poor", on the scale from A, best, to E, worst. */
internal val HealthRating.inWords: String get() = grade?.let { "${it.letter}, ${it.label}" } ?: CANNOT_RATE

internal val ArtificialRating.inWords: String get() = level?.label ?: CANNOT_RATE

/** "2 artificial additives", which is what sets products of the same level apart. Null when there is nothing to count. */
internal val ArtificialRating.count: String?
    get() = when {
        artificialCount == 1 -> "1 artificial additive"
        artificialCount > 1 -> "$artificialCount artificial additives"
        additives.size == 1 -> "1 additive"
        additives.size > 1 -> "${additives.size} additives"
        else -> null
    }

/** Titles for products the data has no name for. */
internal val ProductFacts.title: String
    get() = withoutWebCode(name).trim().ifEmpty { if (source == FactsSource.LABEL_PHOTO) "Label without a name" else brand?.trim().orEmpty().ifEmpty { "Product without a name" } }

/** "McVitie's, 400 g". */
internal val ProductFacts.brandAndSize: String
    get() = listOfNotNull(brand?.let(::withoutWebCode)?.takeIf { it.isNotBlank() && it.trim() != title }, quantityText?.takeIf { it.isNotBlank() }).joinToString(", ") { it.trim() }

/** Where the facts came from and how old they are. */
internal fun sourceOf(facts: ProductFacts, asOfMillis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val asOf = "${dateOf(asOfMillis, zone)}${ageOf(asOfMillis, nowMillis, zone)?.let { ", $it" }.orEmpty()}"
    return when {
        facts.source == FactsSource.OPEN_FOOD_FACTS -> "Product data from Open Food Facts, as it was on $asOf. It has gaps, and recipes change."
        facts.isAlsoListed -> "The ingredients were read from your photo. The rest is from Open Food Facts, as it was on $asOf."
        else -> "Read from the photo you took on $asOf. The photo itself was not kept."
    }
}

/** A listed product whose ingredients came from a photo, because its own list did not say enough. */
internal val ProductFacts.isAlsoListed get() = nutriScore != null || novaGroup != null || categoryTags.isNotEmpty() || !brand.isNullOrBlank()

private val DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)

private fun dateOf(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone).format(DAY)

private fun ageOf(millis: Long, nowMillis: Long, zone: ZoneId): String? {
    fun day(at: Long) = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(day(millis), day(nowMillis))
    return when {
        days < 0 -> null
        days == 0L -> "today"
        days == 1L -> "yesterday"
        days < 14 -> "$days days ago"
        days < 60 -> "${days / 7} weeks ago"
        days < 730 -> "${days / 30} months ago"
        else -> "${days / 365} years ago"
    }
}

/** Ingredients with the allergens the data marks set apart: "_wheat_ flour" gives "wheat flour" and the range of "wheat". */
internal fun ingredientsWithStress(raw: String): Pair<String, List<IntRange>> {
    val marked = withoutWebCode(raw).replace(SPACES, " ")
    val text = StringBuilder()
    val stressed = ArrayList<IntRange>()
    var from = 0
    for (mark in MARKED.findAll(marked)) {
        text.append(marked, from, mark.range.first)
        if (text.lastOrNull()?.isLetterOrDigit() == true) text.append(' ')
        val start = text.length
        text.append(mark.groupValues[1])
        stressed += start until text.length
        from = mark.range.last + 1
        if (marked.getOrNull(from)?.isLetterOrDigit() == true) text.append(' ')
    }
    text.append(marked, from, marked.length)
    return text.toString() to stressed
}

private val SPACES = Regex(" {2,}")
private val MARKED = Regex("_+([^_\\n]+)_+")

/** What is wrong with a barcode someone typed, or null when it can be looked up. */
internal fun problemWithBarcode(digits: String): String? = when {
    Barcode.readings(digits).isNotEmpty() -> null
    digits.length in BARCODE_LENGTHS -> "One of the digits must be wrong. Compare them with the packet."
    else -> "A barcode has 8, 12 or 13 digits. This one has ${digits.length}."
}

internal const val MOST_DIGITS = 14
private val BARCODE_LENGTHS = setOf(8, 12, 13, MOST_DIGITS)
