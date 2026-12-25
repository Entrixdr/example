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

    @Query(
        """
        SELECT p.* FROM products p JOIN product_categories c ON c.barcode = p.barcode
        WHERE c.tag = :tag ORDER BY p.fetchedAtMillis DESC, p.barcode LIMIT :limit
        """,
    )
    suspend fun inCategory(tag: String, limit: Int): List<ProductEntity>

    @Query("DELETE FROM products WHERE barcode = :barcode")
    suspend fun delete(barcode: String)

    @Transaction
    suspend fun save(products: List<ProductEntity>) {
        upsert(products)
        for (p in products) deleteCategories(p.barcode)
        insertCategories(products.flatMap { p -> p.categoryTags.distinct().map { ProductCategoryEntity(p.barcode, it) } })
    }

    @Upsert
    suspend fun upsert(products: List<ProductEntity>)

    @Query("DELETE FROM product_categories WHERE barcode = :barcode")
    suspend fun deleteCategories(barcode: String)

    @Insert
    suspend fun insertCategories(categories: List<ProductCategoryEntity>)
}
