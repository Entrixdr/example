package app.aisle.data

import android.content.Context
import android.os.SystemClock
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import app.aisle.BuildConfig
import app.aisle.aisles.AisleNow
import app.aisle.aisles.StayOnPhone
import app.aisle.data.builtin.BuiltInProducts
import app.aisle.data.db.AisleDatabase
import app.aisle.walk.WalkController
import app.aisle.walk.phoneWalkController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Holds everything that lives as long as the app. Create one, in Application.onCreate. */
class AppContainer(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    private val app: Context = context.applicationContext

    private val database by lazy { Room.databaseBuilder(app, AisleDatabase::class.java, "aisle.db").build() }

    val shopping: ShoppingRepository by lazy { RoomShoppingRepository(database, clock) }

    val products: ProductRepository get() = openFoodFacts
    val productsOnPhone: ProductsOnPhone get() = openFoodFacts

    private val openFoodFacts by lazy {
        val client = OpenFoodFactsClient(
            http = OpenFoodFactsClient.httpClient(),
            baseUrl = OpenFoodFactsClient.BASE_URL,
            userAgent = "Aisle/${BuildConfig.VERSION_NAME} (Android)",
            // Unlike the time of day, this one is never set back.
            clock = SystemClock::elapsedRealtime,
        )
        OpenFoodFactsRepository(database.products(), client, BuiltInProducts(app, BuildConfig.VERSION_CODE), clock)
    }

    val compare: CompareRepository by lazy { RoomCompareRepository(database, clock) }

    val storeMap: StoreMapRepository by lazy { RoomStoreMapRepository(database, clock) }

    val aisles: AisleRepository by lazy { RoomAisleRepository(database) }

    /** One for all screens, so that they agree on where the user is. */
    val aisleNow: AisleNow by lazy { AisleNow(shopping, aisles, storeMap, StayOnPhone(app), clock) }

    val walk: WalkController by lazy { phoneWalkController(app, shopping, storeMap, settings, clock) }

    val settings: SettingsRepository by lazy {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        DataStoreSettingsRepository(DataStoreSettingsRepository.openStore(scope) { app.preferencesDataStoreFile("settings") })
    }
}
