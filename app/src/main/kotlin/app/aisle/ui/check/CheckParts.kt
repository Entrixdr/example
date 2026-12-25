package app.aisle.ui.check

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/**
 * A page with its buttons at the bottom, in reach of a thumb. Notices appear just above them. With [isAside] the buttons
 * stand beside the page instead, which leaves it the whole height of a low window.
 */
@Composable
internal fun Docked(
    notices: SnackbarHostState,
    dock: @Composable ColumnScope.() -> Unit,
    isAside: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val page: @Composable (Modifier) -> Unit = {
        Box(it) {
            content()
            SnackbarHost(notices, Modifier.align(Alignment.BottomCenter))
        }
    }
    if (isAside) Row(Modifier.fillMaxSize().statusBarsPadding()) {
        page(Modifier.weight(1f).fillMaxHeight())
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            Modifier.width(280.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
            Arrangement.spacedBy(8.dp, Alignment.Bottom),
            content = dock,
        )
    } else Column(Modifier.fillMaxSize().statusBarsPadding()) {
        page(Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp), content = dock)
        }
    }
}

/** Letters so large that what usually fits side by side has to go one below the other. */
@Composable
@ReadOnlyComposable
internal fun isLargeText() = LocalDensity.current.fontScale > 1.3f

@Composable
internal fun BackButton(onBack: () -> Unit, modifier: Modifier = Modifier) =
    IconButton(onBack, modifier.size(56.dp)) { Icon(Icons.AutoMirrored.Default.ArrowBack, contentDescription = "Back") }

/** The first line of a page, with the way back beside it. */
@Composable
internal fun PageTitle(title: String, onBack: () -> Unit, detail: String = "") {
    Row(Modifier.fillMaxWidth().padding(end = 16.dp)) {
        BackButton(onBack)
        Column(Modifier.padding(top = 12.dp).semantics(mergeDescendants = true) { heading() }) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (detail.isNotEmpty()) Quiet(detail)
        }
    }
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.semantics { heading() },
    style = MaterialTheme.typography.titleLarge,
    color = MaterialTheme.colorScheme.primary,
)

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A line that opens to show more. */
@Composable
internal fun Expandable(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (isOpen) "close" else "open") { isOpen = !isOpen }
                .semantics { stateDescription = if (isOpen) "open" else "closed" }
                .heightIn(min = 56.dp).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(
                if (isOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (isOpen) {
            Column(
                Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }
}
