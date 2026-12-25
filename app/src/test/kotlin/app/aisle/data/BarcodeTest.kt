package app.aisle.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarcodeTest {
    private fun code(raw: String) = Barcode.parse(raw)?.code

    @Test
    fun `valid EAN-13, EAN-8, UPC-A and GTIN-14 are kept as scanned`() {
        for (c in listOf("3017620422003", "96385074", "049000006346", "10012345678902")) assertEquals(c, code(c))
        assertEquals("3017620422003", code(" 3017620422003\n"))
    }

    @Test
    fun `UPC-E is expanded to UPC-A for every compression pattern`() {
        assertEquals("049000006346", code("04963406"))
        assertEquals("012100003454", code("01234514"))
        assertEquals("012200003453", code("01234523"))
        assertEquals("012300000451", code("01234531"))
        assertEquals("012340000053", code("01234543"))
        assertEquals("012345000058", code("01234558"))
        assertEquals("012345000096", code("01234596"))
    }

    @Test
    fun `a wrong check digit is refused`() {
        for (c in listOf("3017620422004", "96385075", "049000006345", "10012345678901", "04963407")) assertNull(c, code(c))
    }

    @Test
    fun `other lengths and characters are refused`() {
        for (c in listOf("", "12", "4006381", "123456789", "https://example.com", "301762042200X", "00000000")) {
            assertNull(c, code(c))
        }
        assertNull("digits of other scripts", code("\u0663\u0660\u0661\u0667\u0666\u0662\u0660\u0664\u0662\u0662\u0660\u0660\u0663"))
    }

    @Test
    fun `the same product scanned in different forms shares a cache key`() {
        val key = "0049000006346"
        for (c in listOf("04963406", "049000006346", "0049000006346", "00049000006346")) {
            assertEquals(c, key, Barcode.parse(c)?.cacheKey)
        }
        assertEquals("96385074", Barcode.parse("96385074")?.cacheKey)
        assertEquals("10012345678902", Barcode.parse("10012345678902")?.cacheKey)
    }
}
