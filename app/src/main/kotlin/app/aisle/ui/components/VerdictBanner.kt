package app.aisle.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aisle.core.diet.Verdict
import app.aisle.ui.theme.AisleTheme
import app.aisle.ui.theme.Tone

@Composable
fun Verdict.tone(): Tone = when (this) {
    Verdict.CONFLICT -> AisleTheme.colors.conflict
    Verdict.MAY_CONTAIN -> AisleTheme.colors.mayContain
    Verdict.UNKNOWN -> AisleTheme.colors.unknown
    Verdict.NOTHING_FOUND -> AisleTheme.colors.nothingFound
}

/** The headline result of a diet check. The words carry the meaning; colour only backs them up. */
@Composable
fun VerdictBanner(verdict: Verdict, headline: String, detail: String, modifier: Modifier = Modifier) {
    val tone = verdict.tone()
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = tone.container, contentColor = tone.content) {
        Column(Modifier.semantics(mergeDescendants = true) {}.padding(20.dp)) {
            Text(headline, style = MaterialTheme.typography.headlineMedium)
            if (detail.isNotBlank()) Text(detail, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
