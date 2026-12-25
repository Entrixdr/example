package app.aisle.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

@Dao
interface ProductDao {
    @Query("SELECT * FROM products WHERE barcode = :barcode")
    suspend fun product(barcode: String): ProductEntity?

    /** Products with a name and at least one of [tags], most shared tags first. */
    @Query(
        """
        SELECT p.* FROM products p JOIN product_categories c ON c.barcode = p.barcode
        WHERE c.tag IN (:tags) AND p.barcode NOT IN (:except) AND p.name != ''
        GROUP BY p.barcode ORDER BY COUNT(*) DESC, p.fetchedAtMillis DESC, p.barcode LIMIT :limit
        """,
    )
    suspend fun sharing(tags: List<String>, except: List<String>, limit: Int): List<ProductEntity>

    @Query("DELETE FROM products WHERE barcode = :barcode")
    suspend fun delete(barcode: String)

    @Transaction
    suspend fun save(product: ProductEntity) {
        upsert(product)
        deleteCategories(product.barcode)
        insertCategories(product.categoryTags.distinct().map { ProductCategoryEntity(product.barcode, it) })
    }

    @Upsert
    suspend fun upsert(product: ProductEntity)

    @Query("DELETE FROM product_categories WHERE barcode = :barcode")
    suspend fun deleteCategories(barcode: String)

    @Insert
    suspend fun insertCategories(categories: List<ProductCategoryEntity>)
}
