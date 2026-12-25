package app.aisle.data

import android.database.sqlite.SQLiteException
import android.util.Log
import java.io.IOException

/** Whether [write] went through. On a phone without space left it does not, which must not close the app. */
internal suspend fun isStored(write: suspend () -> Unit): Boolean = try {
    write()
    true
} catch (e: SQLiteException) {
    refused(e)
} catch (e: IOException) {
    refused(e)
}

private fun refused(e: Exception): Boolean {
    Log.w("Aisle", "Something could not be saved", e)
    return false
}
