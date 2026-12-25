package app.aisle.ui.map

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aisle.core.map.Answers
import app.aisle.core.map.Found
import app.aisle.core.map.Guess
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton
import kotlinx.coroutines.delay

/** The most the search gives at once. */
private const val MOST_ANSWERS = 20
private const val FEWEST_LETTERS = 2

/** Under the field while someone is asking: the aisles of the shop, and the answers from the second letter on. */
@Composable
internal fun FindPage(find: Find, modifier: Modifier = Modifier) {
    val state = find.state
    val actions = find.actions
    BackHandler(onBack = find::back)
    val list = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    // Whoever looks further down wants to see more than what is above the keyboard.
    val isDragged by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isDragged) { if (isDragged) keyboard?.hide() }
    val isAsking = find.query.count { !it.isWhitespace() } >= FEWEST_LETTERS
    // The best answer is always the one on top, but turning the phone does not lose the place.
    LaunchedEffect(state.aisle?.aisle?.id) { if (state.aisle != null) keyboard?.hide() }
    val question = "${state.answered?.query} ${state.aisle?.aisle?.id}"
    var shownFor by rememberSaveable { mutableStateOf(question) }
    LaunchedEffect(question) { if (question != shownFor) list.scrollToItem(0).also { shownFor = question } }
    LazyColumn(modifier.fillMaxSize().imePadding(), list, contentPadding = PaddingValues(bottom = 16.dp)) {
        val answered = state.answered
        when {
            state.shelves == Shelves.READING -> item { Waiting() }
            state.shelves == Shelves.FAILED || isAsking && answered != null && answered.answers == null ->
                item { Notice("The search is not working", "Your list and the map are still there. Aisle tries again when something new is seen.") {} }
            isAsking && answered != null -> answers(answered.query, answered.answers!!, state, actions)
            isAsking -> Unit
            state.aisle != null -> inAisle(state.aisle, state, actions)
            else -> aisles(state, actions)
        }
    }
}

/** Only for a big shop on a slow phone. Otherwise it would flash up and be gone. */
@Composable
private fun Waiting() {
    var isLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(600)
        isLong = true
    }
    if (isLong) Quiet("Reading what was seen in this shop. One moment.", Modifier.padding(16.dp))
}

private fun LazyListScope.aisles(state: FindState, actions: FindActions) {
    if (state.shelves == Shelves.EMPTY) {
        item {
            Notice("Nothing to find yet", "Add shelves first. Everything the camera reads there can then be found here, with its aisle.") {
                MainButton("Add shelves", actions.addShelves, Modifier.fillMaxWidth())
            }
        }
    }
    items(state.aisles, key = { it.aisle.id }) { row ->
        OpenRow({ actions.openAisle(row.aisle.id) }, "see what is there") {
            Text(row.aisle.name, style = MaterialTheme.typography.titleLarge)
            val holds = if (row.holds.isEmpty()) null else names(row.holds, most = 4)
            Quiet(holds ?: if (row.products == 0) "Nothing seen here yet" else products(row.products))
        }
    }
    when {
        state.aisles.isNotEmpty() -> item {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                if (state.shelves == Shelves.THERE) SideButton("Add shelves", actions.addShelves, Modifier.fillMaxWidth())
                SideButton("Rename or arrange the aisles", actions.arrangeAisles, Modifier.fillMaxWidth())
            }
        }
        state.shelves == Shelves.THERE -> item {
            Notice("Type what they ask for", "A word is enough, such as cornflour or loo roll. This shop has no aisles yet. Once it has, every answer can say which one.") {
                SideButton("Name the aisles", actions.arrangeAisles, Modifier.fillMaxWidth())
            }
        }
    }
}

private fun LazyListScope.inAisle(inside: InAisle, state: FindState, actions: FindActions) {
    item {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
            Text(inside.aisle.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Quiet(if (inside.groups.isEmpty()) "Nothing seen here yet" else products(inside.groups.sumOf { it.second.size }))
        }
    }
    if (inside.groups.isEmpty()) item { SideButton("Add shelves", actions.addShelves, Modifier.fillMaxWidth().padding(16.dp)) }
    val isOneGroup = inside.groups.size == 1
    for ((label, products) in inside.groups) {
        if (!isOneGroup) item { GroupHeading(label ?: "Not on the drawing") }
        items(products, key = { it.itemKey }) { product ->
            val place = product.placeIn(inside.aisle)
            OpenRow({ actions.choose(product.itemKeys) }, "show it on the map") {
                Text(product.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                SeenLine(place.seenInWords(state.nowMillis), place.mayHaveMoved)
            }
        }
    }
}

private fun LazyListScope.answers(query: String, answers: Answers, state: FindState, actions: FindActions) {
    val isUnseen = answers.found.all { it.isOnlyClose }
    val hasClose = answers.found.isNotEmpty()
    if (isUnseen) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(4.dp)) {
                Text(if (hasClose) "Nothing is called that" else "Not on the map yet", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Quiet(
                    when {
                        hasClose -> "Nobody has seen “$query” here. This comes close, so check that it is what is wanted."
                        answers.guesses.isNotEmpty() -> "Nobody has seen “$query” here. This is only a guess:"
                        else -> "Nobody has seen “$query” here, or anything like it, so there is not even a guess."
                    },
                )
            }
        }
    }
    items(answers.found, key = { it.itemKey }) { AnswerRow(it, state, isBest = it == answers.found.first()) { actions.choose(it.itemKeys) } }
    if (hasClose && answers.guesses.isNotEmpty()) item { GroupHeading("If it is none of these, a guess") }
    items(answers.guesses) { GuessRow(it, actions) }
    if (isUnseen) item { SideButton("Add it to the map", { actions.startAdding(query) }, Modifier.fillMaxWidth().padding(16.dp)) }
    if (answers.found.size >= MOST_ANSWERS) item { Quiet("These $MOST_ANSWERS fit best. Type more of the name to see others.", Modifier.padding(16.dp)) }
}

/** The aisle first, then what it is and how to spot it. A screen reader says the best one while someone is still typing. */
@Composable
private fun AnswerRow(found: Found, state: FindState, isBest: Boolean, onClick: () -> Unit) {
    val place = found.place
    val description = spoken(found, state.nowMillis, under = state.sections[place.sectionId])
    AnswerFrame(
        Modifier.clickable(onClickLabel = "show it on the map", role = Role.Button, onClick = onClick).clearAndSetSemantics {
            contentDescription = description
            if (isBest) liveRegion = LiveRegionMode.Polite
        },
        // In a shop without aisles there is nothing to miss.
        sign = if (place.aisle == null && state.aisles.isEmpty()) null else ({ AisleSign(place, found.isOnlyClose, it) }),
    ) {
        if (found.isOnlyClose) Quiet("Close match")
        Text(found.name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        val nextTo = place.nextTo()
        if (nextTo != null) {
            // Without an aisle this is the best there is to say.
            Text(
                nextTo,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (place.aisle == null) FontWeight.SemiBold else null,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (place.aisle == null) state.sections[place.sectionId]?.let { Quiet("On the map under $it") }
        SeenLine(place.seenInWords(state.nowMillis), place.mayHaveMoved)
        for (other in found.otherPlaces) Quiet(other.alsoInWords(state.nowMillis))
    }
}

@Composable
private fun GuessRow(guess: Guess, actions: FindActions) {
    val description = spoken(guess)
    val aisle = guess.aisle
    val open = if (aisle == null) Modifier else Modifier.clickable(onClickLabel = "see what is there", role = Role.Button) { actions.openAisle(aisle.id) }
    AnswerFrame(open.clearAndSetSemantics { contentDescription = description }, sign = if (aisle == null) null else ({ AisleSign(aisle.name, SignLook.GUESS, it) })) {
        Text(if (aisle == null) "Maybe near ${both(guess.like)}" else guess.why(), style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Quiet("A guess. Nobody has seen it there.")
    }
}

/** The signs stand in a column of their own, so that the eye runs down them. With large letters they take a line. */
@Composable
private fun AnswerFrame(modifier: Modifier, sign: (@Composable (Modifier) -> Unit)?, words: @Composable ColumnScope.() -> Unit) {
    Column {
        if (sign == null || LocalDensity.current.fontScale >= 1.3f) {
            Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
                sign?.invoke(Modifier)
                words()
            }
        } else {
            Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(14.dp)) {
                sign(Modifier.width(108.dp))
                Column(Modifier.weight(1f), content = words)
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** That something may have moved is as important as where it was. */
@Composable
internal fun SeenLine(text: String, mayHaveMoved: Boolean) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    fontWeight = if (mayHaveMoved) FontWeight.SemiBold else null,
    color = if (mayHaveMoved) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun OpenRow(onClick: () -> Unit, does: String, words: @Composable ColumnScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = does, role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), content = words)
        Icon(Icons.AutoMirrored.Default.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun GroupHeading(text: String) = Text(
    text,
    Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 2.dp).semantics { heading() },
    style = MaterialTheme.typography.titleLarge,
    color = MaterialTheme.colorScheme.primary,
)

@Composable
private fun Notice(title: String, text: String, button: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        button()
    }
}

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
