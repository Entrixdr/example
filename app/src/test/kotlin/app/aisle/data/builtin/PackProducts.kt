package app.aisle.data.builtin

import android.database.sqlite.SQLiteDatabase
import app.aisle.core.diet.ProductFacts
import java.io.File
import java.util.zip.GZIPOutputStream

/** Writes [products] the way tools/build_products.py does. Earlier ones count as scanned more often. */
fun packProducts(directory: File, products: List<ProductFacts>): File {
    val plain = File(directory, "plain.db")
    SQLiteDatabase.openOrCreateDatabase(plain, null).use { db ->
        db.execSQL(
            "CREATE TABLE product (code INTEGER PRIMARY KEY, name TEXT NOT NULL, brand TEXT, quantity TEXT, " +
                "ingredients TEXT, ingredients_lang TEXT, allergens TEXT, traces TEXT, analysis TEXT, labels TEXT, " +
                "additives TEXT, categories TEXT, nutri_score TEXT, nova INTEGER, " +
                "sugars REAL, salt REAL, saturated_fat REAL, fiber REAL, protein REAL)",
        )
        db.execSQL("CREATE TABLE category (id INTEGER PRIMARY KEY, tag TEXT NOT NULL UNIQUE)")
        db.execSQL(
            "CREATE TABLE in_category (category INTEGER NOT NULL, scans INTEGER NOT NULL, code INTEGER NOT NULL, " +
                "PRIMARY KEY (category, scans DESC, code)) WITHOUT ROWID",
        )
        products.forEachIndexed { i, p ->
            fun list(tags: Collection<String>) = tags.joinToString(",").ifEmpty { null }
            db.execSQL(
                "INSERT INTO product VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                arrayOf<Any?>(
                    p.barcode!!.toLong(), p.name, p.brand, p.quantityText, p.ingredientsText, p.ingredientsLanguage,
                    list(p.allergenTags), list(p.tracesTags), list(p.analysisTags), list(p.labelTags),
                    list(p.additiveTags), list(p.categoryTags), p.nutriScore?.toString(), p.novaGroup,
                    p.nutrition.sugars, p.nutrition.salt, p.nutrition.saturatedFat, p.nutrition.fiber, p.nutrition.protein,
                ),
            )
            for (tag in p.categoryTags) {
                db.execSQL("INSERT OR IGNORE INTO category (tag) VALUES (?)", arrayOf(tag))
                db.execSQL(
                    "INSERT INTO in_category SELECT id, ?, ? FROM category WHERE tag = ?",
                    arrayOf<Any?>(products.size - i, p.barcode!!.toLong(), tag),
                )
            }
        }
    }
    val packed = File(directory, "products.bin")
    GZIPOutputStream(packed.outputStream()).use { out -> plain.inputStream().use { it.copyTo(out) } }
    return packed
}
