package app.aisle.ui.check

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aisle.core.quality.RankBy
import app.aisle.ui.components.LettersUpTo
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.isLowWindow

@Composable
internal fun CompareView(view: CheckView.Compare, list: LazyListState, notices: SnackbarHostState, actions: CheckActions) {
    Docked(
        notices,
        dock = {
            if (view.size > 1) SortSwitch(view.by, actions.sortBy)
            MainButton(if (view.size == 0) "Scan a product" else "Scan next", actions.scanAnother, Modifier.fillMaxWidth())
        },
        isAside = isLowWindow(),
    ) {
        LazyColumn(Modifier.fillMaxSize().semantics { paneTitle = "Compare" }, list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                PageTitle(
                    "Compare", actions.back,
                    if (view.size == 0) "Nothing to compare" else "Checked on this trip",
                )
            }
            item { Spacer(Modifier.height(8.dp)) }
            products(view.suitable, view.by, actions)
            part("Could not be checked for your diet", view.unchecked, view.by, actions)
            part("May not suit your diet", view.doubtful, view.by, actions)
            part("Does not suit your diet", view.unsuitable, view.by, actions)
            if (view.size > 1) {
                item {
                    TextButton(actions.clear, Modifier.padding(start = 8.dp, top = 8.dp).heightIn(min = 56.dp)) {
                        Text("Clear all", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.part(title: String, products: List<ComparedProduct>, by: RankBy, actions: CheckActions) {
    if (products.isEmpty()) return
    item(key = title) { Heading(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp)) }
    products(products, by, actions)
}

private fun LazyListScope.products(products: List<ComparedProduct>, by: RankBy, actions: CheckActions) =
    items(products, key = { it.id }) { (id, product) ->
        Row(Modifier.animateItem()) {
            ProductRow(product, by, { actions.openProduct(id) }, Modifier.weight(1f))
            IconButton({ actions.remove(id) }, Modifier.size(56.dp)) {
                Icon(
                    Icons.Default.Close, contentDescription = "Remove ${product.facts.title}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

@Composable
private fun SortSwitch(by: RankBy, onChange: (RankBy) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        RankBy.entries.forEachIndexed { i, choice ->
            SegmentedButton(
                selected = by == choice,
                onClick = { onChange(choice) },
                shape = SegmentedButtonDefaults.itemShape(i, RankBy.entries.size, MaterialTheme.shapes.medium),
                modifier = Modifier.heightIn(min = 56.dp).fillMaxHeight(),
                // Beside the page there is little width, and a word of large letters has to stay in one piece.
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                icon = {},
            ) {
                LettersUpTo(if (isLowWindow()) 1.6f else Float.MAX_VALUE) {
                    Text(
                        if (choice == RankBy.HEALTHIEST) "Healthiest" else "Least artificial",
                        style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
