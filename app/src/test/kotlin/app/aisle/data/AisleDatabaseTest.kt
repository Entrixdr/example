package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.data.db.AisleDatabase
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AisleDatabaseTest {
    /** Room's fingerprint of the tables of every version that was handed to someone. A line here is never changed, only added. */
    private val handedOver = mapOf(1 to "6b8fd3a91734f03cbae43c4052c0814b")

    @Test
    fun `the tables do not change without a new database version`() {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        val storage = db.openHelper.writableDatabase
        val tables = storage.query("SELECT identity_hash FROM room_master_table").use { it.moveToFirst(); it.getString(0) }
        assertEquals(
            "The app cannot open what is on the phone when its tables changed. Raise the version in AisleDatabase, give " +
                "AppContainer a migration from the one before, and add the new version here.",
            handedOver[storage.version], tables,
        )
        db.close()
    }
}
