package app.aisle.data

import androidx.room.withTransaction
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.ProductFacts
import app.aisle.data.db.AisleDatabase
import app.aisle.data.db.CheckedProductEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RoomCompareRepository(private val db: AisleDatabase, private val clock: () -> Long) : CompareRepository {
    private val dao = db.checked()

    override val checked: Flow<List<CheckedProduct>> =
        dao.all().distinctUntilChanged().map { rows -> rows.map { it.toCheckedProduct() } }

    override suspend fun add(facts: ProductFacts, asOfMillis: Long): Long = db.withTransaction {
        val key = facts.key()
        val known = if (key.isEmpty()) null else dao.withBarcode(key)
        val now = maxOf(clock(), dao.lastCheckedAt()?.plus(1) ?: Long.MIN_VALUE)
        val row = CheckedProduct(known?.id ?: 0, facts, asOfMillis, now).toEntity()
        if (known == null) dao.insert(row) else row.id.also { dao.update(row) }
    }

    override suspend fun rename(id: Long, name: String) {
        if (name.isNotBlank()) dao.rename(id, name.trim())
    }

    override suspend fun remove(id: Long) = dao.delete(id)

    override suspend fun clear() = dao.deleteAll()

    override suspend fun restore(products: List<CheckedProduct>) = db.withTransaction {
        for (product in products) {
            val key = product.facts.key()
            if (key.isEmpty() || dao.withBarcode(key) == null) dao.insertIfGone(product.toEntity())
        }
    }

    /** Empty for a label without a barcode, which is never the same product as another. */
    private fun ProductFacts.key(): String = barcode?.let { Barcode.readings(it).firstOrNull()?.cacheKey ?: it }.orEmpty()

    private fun CheckedProduct.toEntity() = CheckedProductEntity(
        id = id, product = facts.toEntity(facts.key(), asOfMillis), isFromPhoto = facts.source == FactsSource.LABEL_PHOTO,
        checkedAtMillis = checkedAtMillis,
    )

    private fun CheckedProductEntity.toCheckedProduct() = CheckedProduct(
        id = id,
        facts = product.toFacts().copy(
            barcode = product.listedCode.ifEmpty { null },
            source = if (isFromPhoto) FactsSource.LABEL_PHOTO else FactsSource.OPEN_FOOD_FACTS,
        ),
        asOfMillis = product.fetchedAtMillis,
        checkedAtMillis = checkedAtMillis,
    )
}
