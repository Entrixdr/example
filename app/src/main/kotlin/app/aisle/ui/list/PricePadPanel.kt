package app.aisle.ui.list

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aisle.core.CartMath
import app.aisle.data.ListItem
import app.aisle.ui.components.AisleIcons
import app.aisle.ui.components.LettersUpTo
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.PriceText
import app.aisle.ui.components.SideButton
import app.aisle.ui.components.isLowWindow
import app.aisle.ui.components.money

internal val PadHeight = 392.dp

/**
 * Opens under the list and does not cover or block it: the next thing can be ticked straight away, with one tap, whether
 * or not a price was given.
 */
@Composable
internal fun PricePadPanel(open: OpenPad, screenHeight: Dp, actions: ListActions) {
    val (item, pad) = open
    AnimatedVisibility(
        remember { MutableTransitionState(false).apply { targetState = true } },
        enter = slideInVertically { it / 3 } + fadeIn(),
        exit = ExitTransition.None,
    ) {
        val shape = MaterialTheme.shapes.large.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))
        Surface(
            Modifier.fillMaxWidth().semantics { paneTitle = "Price of ${item.name}" },
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 12.dp,
            tonalElevation = 0.dp,
        ) {
            val inside = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            if (isLowWindow()) {
                // Letters larger than this would push Save or Put back out of the pad.
                LettersUpTo((screenHeight - 96.dp) / 100.dp) {
                    Row(inside.height(IntrinsicSize.Min), Arrangement.spacedBy(16.dp)) {
                        Column(Modifier.weight(1.2f).fillMaxHeight(), Arrangement.spacedBy(4.dp)) {
                            // The one line that can do with less height when there is not enough.
                            Name(item, actions, Modifier.weight(1f))
                            Amount(item, pad, actions)
                            SkipOrSave(item, pad, actions)
                        }
                        WideKeys(pad, actions, Modifier.weight(1f))
                    }
                }
            } else {
                Column(inside, Arrangement.spacedBy(4.dp)) {
                    Name(item, actions)
                    Amount(item, pad, actions)
                    // In half a screen only the keys scroll.
                    Keys(pad, actions, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
                    SkipOrSave(item, pad, actions, Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun Name(item: ListItem, actions: ListActions, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            item.name,
            Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton({ actions.putBack(item.id) }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text("Put back", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SkipOrSave(item: ListItem, pad: PricePad, actions: ListActions, modifier: Modifier = Modifier) {
    Row(modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
        SideButton("Skip", actions.closePad, Modifier.fillMaxHeight())
        val result = pad.result(item)
        MainButton(saveText(item, pad, result), actions.savePad, Modifier.weight(1f).fillMaxHeight(), enabled = result != null)
    }
}

@Composable
private fun Amount(item: ListItem, pad: PricePad, actions: ListActions) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pad.isOffer) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ actions.changePad { it.fewerForOffer() } }, Modifier.size(48.dp), enabled = pad.offerCount > 2) {
                    Icon(AisleIcons.Minus, contentDescription = "One fewer")
                }
                Text(
                    "${pad.offerCount}",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.headlineMedium,
                )
                IconButton({ actions.changePad { it.moreForOffer() } }, Modifier.size(48.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "One more")
                }
                Text("for", style = MaterialTheme.typography.bodyLarge)
            }
        }
        PriceText(
            pad.amount ?: 0,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineMedium,
            color = if (pad.amount == null) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
        )
        val note = note(item, pad)
        if (note != null) {
            Text(
                note,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun note(item: ListItem, pad: PricePad): String? {
    if (pad.isOffer) return null
    val cents = pad.amount ?: return if (item.quantity > 1) "for one of them" else "What does it cost?"
    val whole = CartMath.lineCents(item.quantity, cents, null)
    return listOfNotNull(
        "last time’s price".takeIf { !pad.isTyped && item.priceIsRemembered },
        whole?.takeIf { item.quantity > 1 }?.let { "for one, ${money(it)} for ${item.quantity}" },
    ).joinToString(", ").ifEmpty { null }
}

@Composable
private fun saveText(item: ListItem, pad: PricePad, result: PadResult?): String = when (result) {
    null -> "Save price"
    is PadResult.Price -> when {
        pad.isTyped -> "Save ${money(result.cents)}"
        item.priceIsRemembered -> "Still ${money(result.cents)}"
        else -> "Keep ${money(result.cents)}"
    }
    is PadResult.Offer -> "Save ${result.offer.quantity} for ${money(result.offer.totalCents)}"
    PadResult.RemovePrice -> "Remove the price"
    PadResult.RemoveOffer -> "Remove the offer"
}

@Composable
private fun Keys(pad: PricePad, actions: ListActions, modifier: Modifier) {
    Column(modifier) {
        for (row in listOf(1..3, 4..6, 7..9)) {
            Row {
                for (digit in row) DigitKey(digit, actions, Modifier.weight(1f))
            }
        }
        Row {
            OfferKey(pad, actions, Modifier.weight(1f))
            DigitKey(0, actions, Modifier.weight(1f))
            EraseKey(actions, Modifier.weight(1f))
        }
    }
}

/** The last row of [Keys] stands at the side, and the rows share what height there is. */
@Composable
private fun WideKeys(pad: PricePad, actions: ListActions, modifier: Modifier) {
    Column(modifier) {
        for (row in listOf(1..3, 4..6, 7..9)) {
            Row(Modifier.weight(1f)) {
                val key = Modifier.weight(1f).fillMaxHeight()
                for (digit in row) DigitKey(digit, actions, key)
                when (row.first) {
                    1 -> EraseKey(actions, key)
                    4 -> OfferKey(pad, actions, key)
                    else -> DigitKey(0, actions, key)
                }
            }
        }
    }
}

@Composable
private fun OfferKey(pad: PricePad, actions: ListActions, modifier: Modifier) {
    Key({ actions.changePad(PricePad::toggleOffer) }, modifier) {
        Text(
            if (pad.isOffer) "One price" else "Offer",
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EraseKey(actions: ListActions, modifier: Modifier) {
    Key({ actions.changePad(PricePad::erase) }, modifier) {
        Icon(AisleIcons.Backspace, contentDescription = "Delete a digit")
    }
}

@Composable
private fun DigitKey(digit: Int, actions: ListActions, modifier: Modifier) {
    Key({ actions.changePad { it.digit(digit) } }, modifier) {
        Text("$digit", style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun Key(onClick: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp),
        contentAlignment = Alignment.Center,
    ) { content() }
}
