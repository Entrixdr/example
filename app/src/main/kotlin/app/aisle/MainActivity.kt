package app.aisle

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.aisle.ui.AisleRoot
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity() {
    private val asked = Channel<Unit>(Channel.CONFLATED)
    private val questions = asked.receiveAsFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // The question is not asked again when the phone is turned, or the app is opened from the list of recent ones.
        val isOld = savedInstanceState != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!isOld) ask(intent)
        setContent { AisleRoot((application as AisleApp).container, questions) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ask(intent)
    }

    private fun ask(intent: Intent) {
        if (intent.action == FIND) asked.trySend(Unit)
    }

    companion object {
        /** Opens the Map tab, ready to type what someone is looking for. */
        const val FIND = "app.aisle.FIND"
    }
}
