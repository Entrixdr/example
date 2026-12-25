package app.aisle.ui.shelf

import android.app.Application
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.OcrBox
import app.aisle.core.diet.ProductFacts
import app.aisle.core.shelf.SeenBarcode
import app.aisle.data.OpenFoodFactsClient
import app.aisle.data.OpenFoodFactsRepository
import app.aisle.data.builtin.BuiltInProducts
import app.aisle.data.builtin.packProducts
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.delay
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shelf with the real product list behind it, and a server that would answer if it were asked. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class ShelfOfflineTest {
    @get:Rule val rig = ViewModelRig()
    @get:Rule val folder = TemporaryFolder()

    private val whole = object : OnScreen {
        override fun map(box: OcrBox) = Rect(box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat())
        override fun shows(box: OcrBox) = true
    }

    @Test fun `no barcode on a shelf ever causes a request`() = rig.run {
        val server = MockWebServer().apply { start() }
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        val packed = packProducts(folder.newFolder(), listOf(ProductFacts(BUILT_IN, "Fresh Custard", "Avonmore", "500 g")))
        val list = OpenFoodFactsRepository(
            db.products(), OpenFoodFactsClient(OpenFoodFactsClient.httpClient(), server.url("/"), "Aisle/1.2.3 (Android)") { rig.now },
            BuiltInProducts(folder.newFolder(), 1) { packed.inputStream() },
        ) { rig.now }
        server.enqueue(MockResponse.Builder().body("""{"code":"$OLD","product":{"code":"$OLD","product_name":"Double Cream","brands":"Elmlea"},"status":1}""").build())
        list.lookup(OLD)
        assertEquals("the one that fills the cache", 1, server.requestCount)
        rig.now += 400L * 24 * 60 * 60 * 1000

        val labels = listOf("£2.50" to BUILT_IN, "£1.80" to OLD, "£3.10" to UNKNOWN, "£4.20" to IN_SHOP)
        val text = Page(width = 2200).also { labels.forEachIndexed { i, (price, _) -> it.text(price, 100 + 500 * i, 200, 80) } }.frame()
        val barcodes = labels.mapIndexed { i, (_, digits) -> SeenBarcode(digits, OcrBox(210 + 500 * i, 296, 360 + 500 * i, 326)) }
        val names = mapOf<Long?, String>(250L to "Avonmore Fresh Custard", 180L to "Elmlea Double Cream", 310L to "", 420L to "")
        val vm = rig.start(ShelfViewModel(rig.shopping, rig.aisles, rig.here, list, SavedStateHandle(), clock = { rig.now }))
        fun shown() = vm.state.value.results.rows.associate { it.priceCents to it.name }
        repeat(12) {
            rig.now += 250
            vm.onFrame(text, whole) { KeptPicture { barcodes } }
            delay(20)
        }
        rig.until("the names") { shown() == names }
        vm.photoTaken(ImageBitmap(12, 10))
        vm.readPhoto({ barcodes }) { scale -> text.scaled(scale) }
        assertEquals(names, shown())
        assertEquals(1, server.requestCount)
        server.close()
        db.close()
    }

    private companion object {
        const val BUILT_IN = "5011004012345"
        const val OLD = "5011004012352"
        const val UNKNOWN = "5011004012369"
        const val IN_SHOP = "2012345678903"
    }
}
