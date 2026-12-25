package app.aisle.ui.check

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aisle.core.quality.Additive
import app.aisle.core.quality.ArtificialRating
import app.aisle.core.quality.HealthGrade
import app.aisle.core.quality.HealthRating
import app.aisle.core.quality.HealthReason
import app.aisle.core.quality.Leaning
import app.aisle.core.quality.ProcessingLevel
import app.aisle.core.quality.RankBy
import app.aisle.core.quality.RatedProduct
import app.aisle.ui.theme.AisleTheme
import app.aisle.ui.theme.Tone
import java.util.Locale

/** Blue to red without green, which would read as "safe". */
@Composable
@ReadOnlyComposable
private fun HealthGrade.tone(): Tone = when (this) {
    HealthGrade.A, HealthGrade.B -> AisleTheme.colors.nothingFound
    HealthGrade.C -> AisleTheme.colors.unknown
    HealthGrade.D -> AisleTheme.colors.mayContain
    HealthGrade.E -> AisleTheme.colors.conflict
}

@Composable
internal fun HealthSection(rating: HealthRating, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
            RatingHeading("How healthy", rating.inWords)
            if (rating.grade == null) Quiet("${rating.missing}.") else HealthScale(rating.grade!!)
        }
        for (reason in rating.reasons) Reason(reason)
    }
}

@Composable
private fun RatingHeading(question: String, answer: String) {
    Column(Modifier.semantics { heading() }) {
        Text(question, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(answer, style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun HealthScale(grade: HealthGrade) {
    Column(Modifier.clearAndSetSemantics { contentDescription = "on a scale from A, best, to E, worst" }) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            for (step in HealthGrade.entries) GradeCell(step, isMarked = step == grade, Modifier.weight(1f), height = if (step == grade) 56.dp else 40.dp)
        }
        ScaleEnds("best", "worst")
    }
}

@Composable
private fun GradeCell(grade: HealthGrade, isMarked: Boolean, modifier: Modifier, height: Dp) {
    val tone = if (isMarked) grade.tone() else Tone(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    val shape = MaterialTheme.shapes.small
    Box(
        modifier.height(height).background(tone.container, shape).then(if (isMarked) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            grade.letter.toString(), color = tone.content,
            style = if (isMarked) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
        )
    }
}

@Composable
private fun ScaleEnds(first: String, last: String) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(16.dp)) {
        for ((text, align) in listOf(first to TextAlign.Start, last to TextAlign.End)) {
            Text(text, Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, textAlign = align, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Reason(reason: HealthReason) {
    val isGood = reason.leaning == Leaning.GOOD
    val tone = if (isGood) AisleTheme.colors.nothingFound else AisleTheme.colors.mayContain
    Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).background(tone.container, MaterialTheme.shapes.small)
                .clearAndSetSemantics { contentDescription = if (isGood) "For it:" else "Against it:" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(14.dp, 3.dp).background(tone.content))
            if (isGood) Box(Modifier.size(3.dp, 14.dp).background(tone.content))
        }
        Text(boldThen(reason.text, ", ${reason.amount}"), style = MaterialTheme.typography.bodyLarge)
    }
}

private fun boldThen(bold: String, rest: String) = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(bold) }
    append(rest)
}

@Composable
internal fun ArtificialSection(rating: ArtificialRating, modifier: Modifier = Modifier) {
    val (artificial, others) = rating.additives.partition { it.isArtificial }
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 20.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
            RatingHeading("How artificial", rating.inWords)
            if (rating.level == null) Quiet("${rating.missing}.") else LevelScale(rating.level!!)
            if (rating.estimated) Quiet("Estimated from the ingredients.")
        }
        if (artificial.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(4.dp)) {
                Text(rating.count!!.replaceFirstChar { it.titlecase(Locale.UK) }, style = MaterialTheme.typography.titleMedium)
                for (additive in artificial) AdditiveLine(additive)
            }
        }
        if (others.isNotEmpty()) {
            val what = if (artificial.isEmpty()) "additive" else "other additive"
            Expandable("${others.size} $what${if (others.size == 1) "" else "s"}") { for (additive in others) AdditiveLine(additive) }
        }
    }
}

@Composable
private fun AdditiveLine(additive: Additive) = Text(
    boldThen(additive.name.replaceFirstChar { it.titlecase(Locale.UK) }, ", ${additive.purpose}"),
    style = MaterialTheme.typography.bodyLarge,
)

@Composable
private fun LevelScale(level: ProcessingLevel) {
    Column(Modifier.clearAndSetSemantics { contentDescription = "step ${level.number} of 4, from not processed to highly processed" }) {
        Steps(level, Modifier.fillMaxWidth(), height = 40.dp, gap = 4.dp)
        ScaleEnds("not processed", "highly processed")
    }
}

/** Stairs filled up to [level]. One neutral colour: how something is made is not a verdict on it. */
@Composable
private fun Steps(level: ProcessingLevel?, modifier: Modifier, height: Dp, gap: Dp) {
    Row(modifier.height(height), Arrangement.spacedBy(gap), Alignment.Bottom) {
        for (step in ProcessingLevel.entries) {
            val isReached = level != null && step <= level
            Box(
                Modifier.weight(1f).height(height * (0.25f + 0.25f * step.ordinal)).background(
                    if (isReached) AisleTheme.colors.unknown.content else MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.shapes.extraSmall,
                ),
            )
        }
    }
}

/** The rating a list is sorted by, small enough to lead a row. The words are beside it. */
@Composable
internal fun RatingMark(product: RatedProduct, by: RankBy, modifier: Modifier = Modifier) {
    val rating = product.rating
    Box(modifier.width(48.dp).height(48.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        val isRated = if (by == RankBy.HEALTHIEST) rating.health.grade != null else rating.artificial.level != null
        when {
            !isRated -> Box(
                Modifier.size(48.dp).border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) { Text("?", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            by == RankBy.HEALTHIEST -> GradeCell(rating.health.grade!!, isMarked = true, Modifier.width(48.dp), height = 48.dp)
            else -> Steps(rating.artificial.level, Modifier.width(48.dp), height = 40.dp, gap = 3.dp)
        }
    }
}

private const val NO_BREAK = '\u00a0'

/** Both ratings in words, for one line. The one that [first] asks about leads. */
internal fun RatedProduct.ratingsInWords(first: RankBy): List<Pair<String, String>> {
    val health = "How healthy: " to rating.health.inWords
    val artificial = "How artificial: " to listOfNotNull(rating.artificial.inWords, rating.artificial.count?.replaceFirst(' ', NO_BREAK)).joinToString(", ")
    return if (first == RankBy.HEALTHIEST) listOf(health, artificial) else listOf(artificial, health)
}
