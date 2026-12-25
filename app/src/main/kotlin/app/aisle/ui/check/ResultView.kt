package app.aisle.ui.check

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import app.aisle.core.diet.EvidenceSource
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.Verdict
import app.aisle.core.quality.RankBy
import app.aisle.core.quality.RatedProduct
import app.aisle.data.ListItem
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton
import app.aisle.ui.components.VerdictBanner
import app.aisle.ui.components.isLowWindow

@Composable
internal fun ResultView(view: CheckView.Result, notices: SnackbarHostState, actions: CheckActions) {
    val facts = view.product.facts
    val isPhoto = facts.source == FactsSource.LABEL_PHOTO
    val announcement = listOfNotNull(facts.title, view.diet?.headline).joinToString(". ")
    Docked(notices, dock = { NextStep(view, actions) }) {
        Column(
            Modifier.fillMaxSize().semantics { paneTitle = announcement }.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PageTitle(facts.title, actions.back, facts.brandAndSize)
                if (isPhoto) Text("Read from your photo", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
            }
            DietResult(view.diet, isPhoto, actions, Modifier.padding(horizontal = 16.dp))
            if (isPhoto) WhatWasRead(view, actions)
            Rule()
            HealthSection(view.product.rating.health, Modifier.padding(horizontal = 20.dp))
            Rule()
            Column {
                ArtificialSection(view.product.rating.artificial)
                Expandable("What does this mean?") { AboutRatings() }
            }
            if (view.swaps != Swaps.NotNeeded) {
                Rule()
                SwapSection(view.swaps, actions)
            }
            Rule()
            if (view.listed == null || view.others > 0) Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                if (view.listed == null) SideButton("Add to list", actions.addToList, Modifier.fillMaxWidth())
                if (view.others > 0) {
                    SideButton(
                        "Compare with ${if (view.others == 1) "the other product" else "${view.others} others"} you checked",
                        actions.openCompare, Modifier.fillMaxWidth(),
                    )
                }
            }
            Column {
                val ingredients = facts.ingredientsText?.takeIf { it.isNotBlank() }
                if (!isPhoto && ingredients != null) {
                    Expandable("Full ingredients") { Text(marked(ingredients, view.product), style = MaterialTheme.typography.bodyLarge) }
                }
                Quiet(view.source, Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
        }
    }
    if (view.naming != null) GiveName(facts.name, view.naming, actions)
}

@Composable
private fun Rule() = HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun DietResult(diet: DietWords?, isPhoto: Boolean, actions: CheckActions, modifier: Modifier) {
    Column(modifier, Arrangement.spacedBy(12.dp)) {
        if (diet == null) {
            Column(Modifier.padding(horizontal = 4.dp), Arrangement.spacedBy(4.dp)) {
                Text("No allergens or diet set up", style = MaterialTheme.typography.headlineSmall)
                Quiet("Say what you avoid, and Aisle looks for it in everything you check.")
            }
            SideButton("Set up allergens and diet", actions.openDiet, Modifier.fillMaxWidth())
            return@Column
        }
        VerdictBanner(diet.verdict, diet.headline, diet.detail)
        for (line in diet.others) OtherFinding(line)
        Text(
            "Aisle can miss things. The label on the packet is what counts.",
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
        )
        // When nothing could be told, it is the main button at the bottom.
        if (diet.verdict != Verdict.UNKNOWN && diet.others.any { it.verdict == Verdict.UNKNOWN }) {
            SideButton(photograph(isPhoto), actions.photographLabel, Modifier.fillMaxWidth())
        }
    }
}

private fun photograph(isPhoto: Boolean) = if (isPhoto) "Take another photo" else "Photograph the ingredients"

@Composable
private fun OtherFinding(line: DietLine) {
    Column(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
        VerdictTag(line.verdict, line.headline, MaterialTheme.typography.titleMedium)
        if (line.detail.isNotEmpty()) Quiet(line.detail, Modifier.padding(horizontal = TagPadding))
    }
}

@Composable
private fun WhatWasRead(view: CheckView.Result, actions: CheckActions) {
    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
        Heading("What was read")
        Quiet("Compare it with the packet. Letters can be misread.")
        Text(marked(view.product.facts.ingredientsText.orEmpty(), view.product), style = MaterialTheme.typography.bodyLarge)
        SideButton(if (view.product.facts.name.isBlank()) "Give it a name" else "Change the name", actions.openNaming, Modifier.fillMaxWidth())
    }
}

@Composable
private fun AboutRatings() {
    Text("These are two separate ratings. A product can do well on one and badly on the other.", style = MaterialTheme.typography.bodyLarge)
    Text(
        "How healthy goes by the sugar, salt, fat, fibre and protein in it, next to similar products. It is not advice about your own health.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Text(
        "How artificial goes by how it is made and what is added. It does not mean that it is harmful.",
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
private fun SwapSection(swaps: Swaps, actions: CheckActions) {
    val found = (swaps as? Swaps.Found)?.products
    Column {
        Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(4.dp)) {
            Heading("Swaps")
            Quiet(
                when {
                    found == null -> "Looking for similar products."
                    found.isEmpty() -> "Nothing similar on your phone does better."
                    else -> "Similar products. This shop may not sell them."
                },
            )
        }
        for (product in found.orEmpty()) {
            ProductRow(product, RankBy.HEALTHIEST, { product.facts.barcode?.let(actions.openSwap) }, Modifier.fillMaxWidth().padding(end = 20.dp))
        }
    }
}

/** The buttons keep their place, but the app does not push something into the trolley that it found a problem with or could not check. */
@Composable
private fun ColumnScope.NextStep(view: CheckView.Result, actions: CheckActions) {
    val listed = view.listed
    val isPicked = listed?.pickedAtMillis != null
    if (listed != null) {
        Text(
            if (isPicked) "In the trolley: ${listed.quantity}" else "On your list" + if (listed.quantity > 1) ": ${listed.quantity}" else "",
            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val add = if (isPicked) "Add one more" else "Add to trolley"
    val verdict = view.diet?.verdict
    val isUnknown = verdict == Verdict.UNKNOWN
    val photograph = photograph(view.product.facts.source == FactsSource.LABEL_PHOTO)
    // On a phone on its side another row of buttons would cover the result.
    val isLow = isLowWindow()
    if (isUnknown && !isLow) MainButton(photograph, actions.photographLabel, Modifier.fillMaxWidth())
    // With large letters only some of them take two lines.
    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        val even = Modifier.weight(1f).fillMaxHeight()
        if (verdict == Verdict.CONFLICT || verdict == Verdict.MAY_CONTAIN) {
            MainButton("Scan next", actions.scanAnother, even)
        } else {
            SideButton("Scan next", actions.scanAnother, even)
        }
        if (verdict == null || verdict == Verdict.NOTHING_FOUND) {
            MainButton(add, actions.addToTrolley, even)
        } else {
            SideButton(add, actions.addToTrolley, even)
        }
        if (isUnknown && isLow) MainButton(photograph, actions.photographLabel, Modifier.weight(1.4f).fillMaxHeight())
    }
}

@Composable
private fun GiveName(name: String, then: Naming, actions: CheckActions) = AisleSheet("Name this product", actions.closeNaming) {
    var text by rememberSaveable { mutableStateOf(name) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    fun save() {
        if (text.isNotBlank()) actions.rename(text)
    }
    OutlinedTextField(
        text,
        { text = it },
        Modifier.fillMaxWidth().focusRequester(field),
        label = { Text("Name") },
        maxLines = 2,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions { save() },
    )
    MainButton(
        when (then) {
            Naming.NOTHING_ELSE -> "Save the name"
            Naming.ADD_TO_TROLLEY -> "Add to trolley"
            Naming.ADD_TO_LIST -> "Add to list"
        },
        ::save, Modifier.fillMaxWidth(), enabled = text.isNotBlank(),
    )
}

/** The ingredients with allergens in bold, as on the packet, and what the diet check found underlined. */
private fun marked(raw: String, product: RatedProduct): AnnotatedString = buildAnnotatedString {
    val (text, stressed) = ingredientsWithStress(raw)
    append(text)
    for (range in stressed) addStyle(SpanStyle(fontWeight = FontWeight.Bold), range.first, range.last + 1)
    for (finding in product.diet?.findings.orEmpty()) {
        if (finding.verdict < Verdict.MAY_CONTAIN || finding.source != EvidenceSource.INGREDIENTS) continue
        val at = text.indexOf(finding.evidence, ignoreCase = true)
        if (at < 0) continue
        addStyle(SpanStyle(fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline), at, at + finding.evidence.length)
    }
}
