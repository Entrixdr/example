package app.aisle.data.builtin

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.core.diet.ProductFacts
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream

/** Runs against the list that really ships. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BuiltInProductsTest {
    @get:Rule val folder = TemporaryFolder()

    private fun asset(): InputStream =
        ApplicationProvider.getApplicationContext<android.content.Context>().assets.open("products.bin")

    private val diskFull = object : InputStream() { override fun read(): Int = throw IOException("disk full") }

    private fun products(version: Int = 1, open: () -> InputStream = ::asset) = BuiltInProducts(folder.root, version, open = open)

    @Test fun `finds a popular product with what the checks need`() = runTest {
        val p = products().find("5000168198491")!!
        assertEquals("Digestive Biscuits", p.name)
        assertEquals("McVitie's", p.brand)
        assertEquals("5000168198491", p.barcode)
        assertEquals('e', p.nutriScore)
        assertEquals(4, p.novaGroup)
        assertTrue(p.ingredientsText!!.contains("wheat flour"))
        assertNotNull(p.nutrition.sugars)
        assertTrue(p.categoryTags.isNotEmpty())
    }

    @Test fun `twelve digit and zero padded forms of a code find the same product`() = runTest {
        val all = products()
        assertEquals(all.find("20724696"), all.find("0000020724696"))
        assertEquals("20724696", all.find("0000020724696")!!.barcode)
    }

    @Test fun `unknown and unreadable codes find nothing`() = runTest {
        val all = products()
        assertNull(all.find("5000000000005"))
        assertNull(all.find(""))
        assertNull(all.find("abc"))
        assertNull(all.find("1' OR '1'='1"))
    }

    @Test fun `similar products share a specific category and leave out the product itself`() = runTest {
        val all = products()
        val crisps = all.find("5060042641000")!!
        val similar = all.similarTo(crisps, 30)
        assertEquals(30, similar.size)
        assertEquals(30, similar.map { it.barcode }.toSet().size)
        assertFalse(similar.any { it.barcode == crisps.barcode })
        assertTrue(similar.all { s -> s.categoryTags.any { it in crisps.categoryTags.takeLast(4) } })
    }

    @Test fun `a product without categories has no similar products`() = runTest {
        assertEquals(emptyList<ProductFacts>(), products().similarTo(ProductFacts(null, "Turkey fillet"), 10))
    }

    @Test fun `is unpacked once even when asked from many places at the same time`() = runTest {
        var opened = 0
        val all = products { opened++; asset() }
        List(8) { async { all.find("5000168198491") } }.awaitAll().forEach { assertNotNull(it) }
        assertEquals(1, opened)
    }

    @Test fun `an app update replaces the old list`() = runTest {
        products(1).find("5000168198491")
        products(2).find("5000168198491")
        assertEquals(listOf("products-2.db"), folder.root.list()!!.filter { it.endsWith(".db") })
    }

    @Test fun `a failed unpack leaves nothing behind that a later try would trust`() = runTest {
        val broken = products { SequenceInputStream(asset().readNBytes(1_000_000).inputStream(), diskFull) }
        assertTrue(runCatching { broken.find("5000168198491") }.exceptionOrNull() is IOException)
        assertEquals("nothing that takes up the last free space", emptyList<String>(), folder.root.list()!!.toList())
        assertNotNull(products().find("5000168198491"))
    }

    @Test fun `a phone without room for the list is not filled up trying`() = runTest {
        var free = BuiltInProducts.ROOM_BYTES - 1
        var opened = 0
        val all = BuiltInProducts(folder.root, 1, freeBytes = { free }) { opened++; asset() }
        assertTrue(runCatching { all.find("5000168198491") }.exceptionOrNull() is IOException)
        assertEquals(0, opened)
        free = BuiltInProducts.ROOM_BYTES
        assertNotNull(all.find("5000168198491"))
        assertTrue(File(folder.root, "products-1.db").length() <= BuiltInProducts.ROOM_BYTES)
    }
}
