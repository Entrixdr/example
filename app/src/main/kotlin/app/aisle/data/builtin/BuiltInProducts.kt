package app.aisle.data.builtin

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * The read-only product list shipped with the app, made by `tools/build_products.py`. It is unpacked to private
 * storage the first time it is needed, and again after an app update. While the phone has no room for that, everything
 * here throws an [IOException].
 */
class BuiltInProducts(
    private val directory: File,
    private val version: Int,
    private val freeBytes: () -> Long = directory::getUsableSpace,
    private val open: () -> InputStream,
) {
    constructor(context: Context, version: Int) :
        this(context.applicationContext.noBackupFilesDir, version, open = { context.applicationContext.assets.open(ASSET) })

    private val mutex = Mutex()
    private var database: SQLiteDatabase? = null
    private val target = File(directory, "products-$version.db")

    suspend fun find(barcode: String): ProductFacts? {
        val code = barcode.toLongOrNull() ?: return null
        return query("SELECT * FROM product WHERE code = ?", arrayOf(code.toString())) { it.toFacts() }.firstOrNull()
    }

    /**
     * Products sharing the most specific categories of [facts], most often scanned first within each category. Broad
     * categories are only reached when the specific ones hold fewer than [limit].
     */
    suspend fun similarTo(facts: ProductFacts, limit: Int): List<ProductFacts> {
        val own = facts.barcode?.toLongOrNull() ?: -1
        val found = LinkedHashMap<String, ProductFacts>()
        for (tag in facts.categoryTags.asReversed().take(MAX_CATEGORIES)) {
            val sameCategory = query(
                "SELECT p.* FROM in_category i JOIN category c ON c.id = i.category JOIN product p ON p.code = i.code " +
                    "WHERE c.tag = ? AND p.code <> ? ORDER BY i.scans DESC LIMIT ?",
                arrayOf(tag, own.toString(), limit.toString()),
            ) { it.toFacts() }
            for (p in sameCategory) if (found.size < limit) found.putIfAbsent(p.barcode!!, p)
            if (found.size >= limit) break
        }
        return found.values.toList()
    }

    /** When the unpacked list turns out to be damaged, it is unpacked again. */
    private suspend fun <T> query(sql: String, args: Array<String>, read: (Cursor) -> T): List<T> =
        withContext(Dispatchers.IO) {
            fun ask(list: SQLiteDatabase) = list.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }
            var list: SQLiteDatabase? = null
            try {
                ask(database().also { list = it })
            } catch (e: CancellationException) {
                throw e
            } catch (e: RuntimeException) {
                Log.w("Aisle", "The product list is unpacked again", e)
                discard(list)
                ask(database())
            }
        }

    private suspend fun database(): SQLiteDatabase = mutex.withLock {
        database ?: SQLiteDatabase.openDatabase(unpacked().path, null, SQLiteDatabase.OPEN_READONLY).also { database = it }
    }

    private suspend fun discard(damaged: SQLiteDatabase?) = mutex.withLock {
        // Another search may have done it already.
        if (database !== damaged) return@withLock
        database?.close()
        database = null
        target.delete()
    }

    private fun unpacked(): File {
        if (target.exists()) return target
        directory.mkdirs()
        directory.listFiles { f -> f.name.startsWith("products-") }?.forEach { it.delete() }
        // Trying anyway would take the last free space for a moment, again with every barcode, and the list is saved there too.
        if (freeBytes() < ROOM_BYTES) throw IOException("No room to unpack the product list")
        // Renamed only once complete, so a full disk or a killed app never leaves half a database behind.
        val partial = File(directory, "products-$version.partial")
        try {
            GZIPInputStream(open()).use { from -> partial.outputStream().use { from.copyTo(it) } }
            if (!partial.renameTo(target)) throw IOException("Could not unpack the product list")
        } finally {
            partial.delete()
        }
        return target
    }

    private fun Cursor.toFacts() = ProductFacts(
        barcode = getLong(getColumnIndexOrThrow("code")).toString().let { if (it.length <= 8) it.padStart(8, '0') else it.padStart(13, '0') },
        name = text("name").orEmpty(),
        brand = text("brand"),
        quantityText = text("quantity"),
        ingredientsText = text("ingredients"),
        ingredientsLanguage = text("ingredients_lang"),
        allergenTags = tags("allergens").toSet(),
        tracesTags = tags("traces").toSet(),
        analysisTags = tags("analysis").toSet(),
        labelTags = tags("labels").toSet(),
        categoryTags = tags("categories"),
        source = FactsSource.OPEN_FOOD_FACTS,
        nutriScore = text("nutri_score")?.firstOrNull(),
        novaGroup = getColumnIndexOrThrow("nova").let { if (isNull(it)) null else getInt(it) },
        additiveTags = tags("additives").toSet(),
        nutrition = Nutrition(number("sugars"), number("salt"), number("saturated_fat"), number("fiber"), number("protein")),
    )

    private fun Cursor.text(column: String): String? = getString(getColumnIndexOrThrow(column))

    private fun Cursor.number(column: String): Double? =
        getColumnIndexOrThrow(column).let { if (isNull(it)) null else getDouble(it) }

    private fun Cursor.tags(column: String): List<String> = text(column)?.split(',').orEmpty()

    companion object {
        /** The day the data was downloaded, 25 December 2026. Change it whenever the asset is rebuilt. */
        const val AS_OF_MILLIS = 1_798_156_800_000L

        /** A little more than the unpacked list takes. */
        internal const val ROOM_BYTES = 60_000_000L
        private const val ASSET = "products.bin"
        private const val MAX_CATEGORIES = 4
    }
}
