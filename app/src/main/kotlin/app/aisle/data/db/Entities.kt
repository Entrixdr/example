package app.aisle.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.RoomWarnings

@Entity(tableName = "stores")
data class StoreEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val hasCard: Boolean = false,
)

/** The active trip is the only one without [finishedAtMillis]. Ids only grow, so they give the order of trips. */
@Entity(
    tableName = "trips",
    foreignKeys = [
        ForeignKey(StoreEntity::class, parentColumns = ["id"], childColumns = ["storeId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("storeId"), Index("finishedAtMillis")],
)
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val storeId: Long,
    val startedAtMillis: Long,
    val finishedAtMillis: Long? = null,
)

@Entity(
    tableName = "trip_items",
    foreignKeys = [
        ForeignKey(TripEntity::class, parentColumns = ["id"], childColumns = ["tripId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tripId"), Index("itemKey")],
)
data class TripItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val name: String,
    val itemKey: String,
    val quantity: Int,
    val priceCents: Long?,
    val multiBuyQuantity: Int?,
    val multiBuyTotalCents: Long?,
    val priceIsRemembered: Boolean,
    val pickedAtMillis: Long?,
    val addedAtMillis: Long,
    val barcode: String?,
)

/**
 * What an item cost where, as confirmed by the user. Kept apart from trip_items so a price outlives an item that was
 * removed or never bought; for the same reason [itemId] and [tripId] are not foreign keys.
 */
@Entity(
    tableName = "confirmed_prices",
    primaryKeys = ["itemId", "tripId", "storeId"],
    foreignKeys = [
        ForeignKey(StoreEntity::class, parentColumns = ["id"], childColumns = ["storeId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("storeId"), Index("itemKey", "confirmedAtMillis")],
)
data class ConfirmedPriceEntity(
    val itemId: Long,
    val tripId: Long,
    val storeId: Long,
    val itemKey: String,
    val priceCents: Long,
    val confirmedAtMillis: Long,
)

/** [barcode] is the same for every form of a product's number; [listedCode] is the form it was looked up by. */
@Entity(tableName = "products")
data class ProductEntity(
    @PrimaryKey val barcode: String,
    val listedCode: String,
    val name: String,
    val brand: String?,
    val quantityText: String?,
    val ingredientsText: String?,
    val ingredientsLanguage: String?,
    val allergenTags: List<String>,
    val tracesTags: List<String>,
    val analysisTags: List<String>,
    val labelTags: List<String>,
    val categoryTags: List<String>,
    val nutriScore: String?,
    val novaGroup: Int?,
    val additiveTags: List<String>,
    val sugars: Double?,
    val salt: Double?,
    val saturatedFat: Double?,
    val fiber: Double?,
    val protein: Double?,
    val fetchedAtMillis: Long,
)

@Entity(
    tableName = "product_categories",
    primaryKeys = ["barcode", "tag"],
    foreignKeys = [
        ForeignKey(ProductEntity::class, parentColumns = ["barcode"], childColumns = ["barcode"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag")],
)
data class ProductCategoryEntity(val barcode: String, val tag: String)

/**
 * A product checked on the active trip. It keeps its own copy of the facts, so the list needs no signal and does not change
 * when the cache does. The barcode in [product] is empty for a photographed label that has none.
 */
@Entity(tableName = "checked_products", indices = [Index("barcode")])
@Suppress(RoomWarnings.PRIMARY_KEY_FROM_EMBEDDED_IS_DROPPED)
data class CheckedProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @Embedded val product: ProductEntity,
    val isFromPhoto: Boolean,
    val checkedAtMillis: Long,
)

/** A product noticed on a shelf or scanned. Ticks are not repeated here: trip_items has them. */
@Entity(
    tableName = "sightings",
    foreignKeys = [
        ForeignKey(TripEntity::class, parentColumns = ["id"], childColumns = ["tripId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tripId", "viewId", "itemKey", unique = true)],
)
data class SightingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val itemKey: String,
    val name: String,
    val priceCents: Long?,
    val atMillis: Long,
    val viewId: Long?,
)

/** One unbroken stretch of step tracking. Its points share an origin; those of another walk do not. */
@Entity(
    tableName = "walks",
    foreignKeys = [
        ForeignKey(TripEntity::class, parentColumns = ["id"], childColumns = ["tripId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tripId")],
)
data class WalkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val startedAtMillis: Long,
)

@Entity(
    tableName = "walk_points",
    primaryKeys = ["walkId", "atMillis"],
    foreignKeys = [
        ForeignKey(WalkEntity::class, parentColumns = ["id"], childColumns = ["walkId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class WalkPointEntity(
    val walkId: Long,
    val atMillis: Long,
    val x: Double,
    val y: Double,
    val driftMetres: Double,
)
