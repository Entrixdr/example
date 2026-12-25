package app.aisle.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.serialization.json.Json

@Database(
    entities = [
        StoreEntity::class,
        TripEntity::class,
        TripItemEntity::class,
        ConfirmedPriceEntity::class,
        ProductEntity::class,
        ProductCategoryEntity::class,
        CheckedProductEntity::class,
        AisleEntity::class,
        SightingEntity::class,
        WalkEntity::class,
        WalkPointEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(StringListConverter::class)
abstract class AisleDatabase : RoomDatabase() {
    abstract fun shopping(): ShoppingDao
    abstract fun products(): ProductDao
    abstract fun storeMap(): StoreMapDao
    abstract fun aisles(): AisleDao
    abstract fun checked(): CheckedProductDao
}

class StringListConverter {
    @TypeConverter
    fun toJson(list: List<String>): String = Json.encodeToString(list)

    @TypeConverter
    fun fromJson(json: String): List<String> = Json.decodeFromString(json)
}
