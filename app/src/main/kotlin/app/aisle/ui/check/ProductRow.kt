package app.aisle.ui.check

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.Verdict
import app.aisle.core.quality.RankBy
import app.aisle.core.quality.RatedProduct
import app.aisle.ui.components.outline
import app.aisle.ui.components.tone

/** A product with its diet result and both ratings in words, read out as one sentence. */
@Composable
internal fun ProductRow(product: RatedProduct, by: RankBy, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val facts = product.facts
    val isStacked = isLargeText()
    Column(
        modifier.clickable(role = Role.Button, onClickLabel = "open", onClick = onClick)
            .heightIn(min = 56.dp).padding(start = 20.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RatingMark(product, by)
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                NameLines(facts)
                if (!isStacked) ResultLines(product, by)
            }
        }
        if (isStacked) ResultLines(product, by)
    }
}

@Composable
private fun NameLines(facts: ProductFacts) {
    Text(facts.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    // Labels without a name are told apart by how they begin.
    val detail = if (facts.name.isBlank() && facts.source == FactsSource.LABEL_PHOTO) "“${facts.ingredientsText.orEmpty().trim()}”" else facts.brandAndSize
    if (detail.isEmpty()) return
    Text(
        detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ResultLines(product: RatedProduct, by: RankBy) {
    product.diet?.let { VerdictTag(it.overall, it.inShort(), MaterialTheme.typography.bodyMedium, Modifier.padding(vertical = 4.dp)) }
    for ((what, rating) in product.ratingsInWords(by)) Quiet(what + rating)
}

/** The banner of a result in small, for one line. */
@Composable
internal fun VerdictTag(verdict: Verdict, text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val tone = verdict.tone()
    Text(
        text,
        modifier.background(tone.container, MaterialTheme.shapes.extraSmall)
            .then(verdict.outline()?.let { Modifier.border(it, MaterialTheme.shapes.extraSmall) } ?: Modifier)
            .padding(horizontal = TagPadding, vertical = 2.dp),
        color = tone.content, fontWeight = FontWeight.SemiBold, style = style,
    )
}

internal val TagPadding = 6.dp
