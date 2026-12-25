package app.aisle.data

import android.content.Context
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import app.aisle.BuildConfig
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.Locale

/** Holds everything that lives as long as the app. Create one, in Application.onCreate. */
class AppContainer(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val app: Context = context.applicationContext

    private val database by lazy { Room.databaseBuilder(app, AisleDatabase::class.java, "aisle.db").build() }

    val shopping: ShoppingRepository by lazy { RoomShoppingRepository(database, clock) }

    val products: ProductRepository by lazy {
        val client = OpenFoodFactsClient(
            http = OpenFoodFactsClient.httpClient(),
            baseUrl = OpenFoodFactsClient.BASE_URL,
            userAgent = "Aisle/${BuildConfig.VERSION_NAME} (Android)",
            clock = clock,
            locale = Locale::getDefault,
        )
        OpenFoodFactsRepository(database.products(), client, clock)
    }

    val settings: SettingsRepository by lazy {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        DataStoreSettingsRepository(DataStoreSettingsRepository.openStore(scope) { app.preferencesDataStoreFile("settings") })
    }
}
