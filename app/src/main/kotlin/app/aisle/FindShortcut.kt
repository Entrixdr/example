package app.aisle

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Where "Find a product" on the app's icon leads. Android closes everything in the task that such a shortcut opens, so one that
 * went to [MainActivity] straight away would lose what the user was in the middle of.
 */
class FindShortcut : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val inTheApp = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.FIND).addFlags(inTheApp))
        finish()
    }
}
