package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.diet.FactsSource
import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CompareRepositoryTest {
    private lateinit var db: AisleDatabase
    private lateinit var shopping: ShoppingRepository
    private lateinit var compare: CompareRepository
    private var now = 1_000L

    private val biscuits = ProductFacts(
        barcode = "5000168198491", name = "Digestive Biscuits", brand = "McVitie's", quantityText = "400 g",
        ingredientsText = "_Wheat_ flour, palm oil, sugar.", ingredientsLanguage = "en", allergenTags = setOf("en:gluten"),
        tracesTags = setOf("en:milk"), analysisTags = setOf("en:palm-oil"), labelTags = setOf("en:vegetarian"),
        categoryTags = listOf("en:snacks", "en:biscuits"), nutriScore = 'e', novaGroup = 4, additiveTags = setOf("en:e500"),
        nutrition = Nutrition(16.6, 1.2, 10.0, 3.6, 7.2),
    )
    private val label = ProductFacts(null, "", ingredientsText = "Pork, salt.", source = FactsSource.LABEL_PHOTO)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        compare = RoomCompareRepository(db) { now }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun checked() = compare.checked.first()
    private suspend fun names() = checked().map { it.facts.name }

    @Test
    fun `everything known about a product comes back as it went in`() = runBlocking {
        val id = compare.add(biscuits, asOfMillis = 500)
        assertEquals(listOf(CheckedProduct(id, biscuits, 500, 1_000)), checked())
    }

    @Test
    fun `the last one checked comes first, also when the clock stands still or goes back`() = runBlocking {
        compare.add(biscuits, 0)
        compare.add(biscuits.copy(barcode = "54491472", name = "Cola"), 0)
        now -= 500
        compare.add(label.copy(name = "Sausages"), 0)
        assertEquals(listOf("Sausages", "Cola", "Digestive Biscuits"), names())
    }

    @Test
    fun `checking a product again moves it up, updates it and keeps its id`() = runBlocking {
        val id = compare.add(biscuits.copy(barcode = "036000291452"), 0)
        compare.add(biscuits.copy(barcode = "54491472", name = "Cola"), 0)
        assertEquals(id, compare.add(biscuits.copy(barcode = "0036000291452", name = "Digestives"), 900))
        assertEquals(listOf("Digestives", "Cola"), names())
        assertEquals(900L, checked().first().asOfMillis)
    }

    @Test
    fun `labels without a barcode are products of their own, and can be named`() = runBlocking {
        val first = compare.add(label, 0)
        val second = compare.add(label, 0)
        assertNotEquals(first, second)
        compare.rename(first, " Pork sausages ")
        compare.rename(second, " ")
        assertEquals(listOf("", "Pork sausages"), names())
        assertEquals(listOf(null, null), checked().map { it.facts.barcode })
        assertEquals(FactsSource.LABEL_PHOTO, checked().first().facts.source)
    }

    @Test
    fun `removing and clearing can be undone`() = runBlocking {
        val id = compare.add(biscuits, 0)
        compare.add(label.copy(name = "Sausages"), 0)
        val before = checked()
        compare.remove(id)
        assertEquals(listOf("Sausages"), names())
        compare.restore(before.filter { it.id == id })
        assertEquals(before, checked())
        compare.clear()
        assertEquals(emptyList<String>(), names())
        compare.restore(before)
        assertEquals(before, checked())
    }

    @Test
    fun `undo leaves a product that was checked again meanwhile as it is`() = runBlocking {
        val id = compare.add(biscuits, 0)
        val before = checked()
        compare.remove(id)
        val again = compare.add(biscuits.copy(name = "Digestives"), 0)
        compare.restore(before)
        assertEquals(listOf(again to "Digestives"), checked().map { it.id to it.facts.name })
    }

    @Test
    fun `an id is never used twice`() = runBlocking {
        val first = compare.add(label, 0)
        compare.clear()
        assertNotEquals(first, compare.add(label, 0))
    }

    @Test
    fun `the list moves with the trip to another store and is emptied when the trip is finished`() = runBlocking {
        compare.add(label.copy(name = "Checked before there was a store"), 0)
        shopping.addStore("Market")
        compare.add(biscuits, 0)
        shopping.switchStore(shopping.addStore("Corner Shop"))
        assertEquals(2, checked().size)
        shopping.finishTrip(keepUnticked = true)
        assertEquals(emptyList<String>(), names())
    }
}
