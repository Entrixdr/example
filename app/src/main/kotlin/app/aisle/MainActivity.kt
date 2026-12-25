package app.aisle

import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.aisle.ui.AisleRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Up to Android 8.1 a new window, so also a turn of the phone, gives the focus to the first view that takes it. This
        // one does, or it would be a text field, and the keyboard would open by itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) findViewById<View>(android.R.id.content).isFocusableInTouchMode = true
        setContent { AisleRoot((application as AisleApp).container) }
    }
}
