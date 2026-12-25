package app.aisle

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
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
        // Up to Android 8.1 a new window, so also a turn of the phone, gives the focus to the first view that takes it. This
        // one does, or it would be a text field, and the keyboard would open by itself. A screen reader would take it for an
        // item as large as the screen.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) findViewById<View>(android.R.id.content).run {
            isFocusableInTouchMode = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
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
