package app.aisle.ui.shelf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.core.Dimension
import app.aisle.core.formatCents
import app.aisle.ui.components.LocalCurrency
import app.aisle.ui.components.PriceText
import app.aisle.ui.theme.AisleTheme

/** [onTouch] is told as soon as a finger lands, before anything under it can move. */
@Composable
fun ShelfResultList(
    results: ShelfResults,
    onTouch: () -> Unit,
    onChoose: (String) -> Unit,
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(),
) {
    val compared = results.groups.flatMap { it.rows }
    LazyColumn(
        modifier.pointerInput(onTouch) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                onTouch()
            }
        },
        contentPadding = padding,
    ) {
        for (group in results.groups) {
            if (results.groups.size > 1) item(contentType = "heading") { GroupHeading(group.dimension.words) }
            rows(group.rows, onChoose)
        }
        if (compared.isNotEmpty() && compared.none { it.note.isBest }) {
            item { Remark("It takes two or more clear tags to find the best value.") }
        }
        if (results.notCompared.isNotEmpty()) {
            item(contentType = "heading") { GroupHeading("Can’t compare") }
            val lacksPrice = results.notCompared.any { it.size != null && it.priceCents == null }
            item { Remark(if (lacksPrice) "The pack size or the price without a card could not be read on these tags." else "No pack size could be read on these tags.") }
            rows(results.notCompared, onChoose)
        }
    }
}

private val Dimension.words get() = when (this) {
    Dimension.WEIGHT -> "Compared by weight"
    Dimension.VOLUME -> "Compared by volume"
    Dimension.COUNT -> "Compared by the piece"
}

private fun LazyListScope.rows(rows: List<ShelfRow>, onChoose: (String) -> Unit) = itemsIndexed(rows, contentType = { _, _ -> "row" }) { i, row ->
    val nextToBest = row.note.isBest || rows.getOrNull(i + 1)?.note?.isBest == true
    ResultRow(row) { onChoose(row.mark) }
    if (i < rows.lastIndex && !nextToBest) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun GroupHeading(text: String) = Text(
    text,
    Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium,
)

@Composable
private fun Remark(text: String) = Text(
    text,
    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.bodyMedium,
)

/** With large text or a narrow screen the price goes below the name instead of next to it. */
@Composable
private fun isTight() = LocalDensity.current.fontScale >= 1.3f

@Composable
fun ResultRow(row: ShelfRow, onClick: () -> Unit) {
    val spoken = spoken(row, LocalCurrency.current)
    val best = AisleTheme.colors.bestValue
    val content = if (row.note.isBest) best.content else LocalContentColor.current
    CompositionLocalProvider(LocalContentColor provides content) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (row.note.isBest) Modifier.padding(horizontal = 8.dp, vertical = 4.dp).clip(MaterialTheme.shapes.small).background(best.container) else Modifier)
                .clickable(onClickLabel = "choose", role = Role.Button, onClick = onClick)
                .clearAndSetSemantics { contentDescription = spoken }
                .heightIn(min = 72.dp)
                .padding(horizontal = if (row.note.isBest) 8.dp else 16.dp, vertical = 10.dp),
        ) {
            Mark(row)
            Spacer(Modifier.width(12.dp))
            if (isTight()) {
                Column(Modifier.weight(1f)) {
                    About(row)
                    Cost(row, Alignment.Start, Modifier.padding(top = 6.dp))
                }
            } else {
                About(row, Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Cost(row, Alignment.End)
            }
        }
    }
}

@Composable
private fun Mark(row: ShelfRow) {
    val color = LocalContentColor.current
    Box(
        Modifier.padding(top = 1.dp).defaultMinSize(minWidth = 30.dp, minHeight = 30.dp)
            .then(if (row.note.isBest) Modifier.background(color, MaterialTheme.shapes.extraSmall) else Modifier.border(1.5.dp, color, MaterialTheme.shapes.extraSmall))
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            row.mark,
            color = if (row.note.isBest) AisleTheme.colors.bestValue.container else color,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        )
    }
}

@Composable
private fun About(row: ShelfRow, modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
    if (row.note.isBest) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Star, contentDescription = null, Modifier.size(20.dp))
            Text(row.note.words!!, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
        }
    }
    Text(row.name.ifBlank { "Name not read" }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
    val quiet = quiet(row)
    details(row, LocalCurrency.current).forEach { Text(it, color = quiet, style = MaterialTheme.typography.bodyMedium) }
    if (row.note.isDoubtful) Text(row.note.words!!, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
}

@Composable
private fun Cost(row: ShelfRow, side: Alignment.Horizontal, modifier: Modifier = Modifier) = Column(modifier, horizontalAlignment = side) {
    val quiet = quiet(row)
    priceNote(row)?.let { Text(it, color = quiet, style = MaterialTheme.typography.bodySmall) }
    val price = row.priceCents ?: row.card?.cents
    if (price != null) PriceText(price, color = if (row.note.isDoubtful || row.priceCents == null) quiet else LocalContentColor.current)
    row.unitPrice?.let {
        Text(
            unitPriceText(it, LocalCurrency.current),
            color = if (row.note.isDoubtful) quiet else Color.Unspecified,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        )
    }
}

@Composable
private fun quiet(row: ShelfRow) = if (row.note.isBest) LocalContentColor.current else MaterialTheme.colorScheme.onSurfaceVariant

internal val RowNote.words get() = when (this) {
    RowNote.NONE -> null
    RowNote.BEST -> "Best value"
    RowNote.BEST_OF_CLEAR -> "Best value we’re sure of"
    RowNote.CHECK_TAG -> "Check the tag"
    RowNote.CHECK_TAG_MAYBE_BEST -> "Check the tag: cheapest, if this is right"
}

private fun priceNote(row: ShelfRow): String? = when {
    row.priceCents == null -> "with a card"
    row.note.isDoubtful -> "looks like"
    else -> null
}

private fun details(row: ShelfRow, symbol: String): List<String> = buildList {
    val card = row.card
    val size = if (row.soldPer != null) "Price per ${row.soldPer.label}" else row.size?.let(::sizeText)
    val offer = row.offer?.let { if (row.paidFor != null) countOfferText(it.quantity, row.paidFor) else offerText(it, symbol) }
    listOfNotNull(size, offer).takeIf { it.isNotEmpty() }?.let { add(it.joinToString(", ")) }
    when {
        card == null -> Unit
        card.hasCard && card.withoutCardCents != null -> add("With your card. ${formatCents(card.withoutCardCents, symbol)} without")
        card.hasCard -> add("With your card")
        row.priceCents == null -> add("Price without a card not read")
        else -> add("${formatCents(card.cents, symbol)} with a card")
    }
}

/** The whole row as one sentence. */
internal fun spoken(row: ShelfRow, symbol: String): String = buildList {
    val price = (row.priceCents ?: row.card?.cents)?.let { formatCents(it, symbol) }
    add("${row.mark}: ${row.name.ifBlank { "Name not read" }}")
    if (row.note.isBest) add(row.note.words!!)
    price?.let { add(listOfNotNull(priceNote(row)?.takeIf { row.priceCents != null }, it, priceNote(row)?.takeIf { row.priceCents == null }).joinToString(" ")) }
    row.unitPrice?.let { add(unitPriceText(it, symbol)) }
    addAll(details(row, symbol))
    if (row.note.isDoubtful) add(row.note.words!!)
}.joinToString(". ")
