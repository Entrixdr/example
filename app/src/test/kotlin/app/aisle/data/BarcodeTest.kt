package app.aisle.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarcodeTest {
    private fun codes(raw: String) = Barcode.readings(raw).map { it.code }

    @Test
    fun `valid EAN-13, EAN-8, UPC-A and GTIN-14 are kept as scanned`() {
        for (c in listOf("3017620422003", "96385074", "049000006346", "10012345678902")) assertEquals(listOf(c), codes(c))
        assertEquals(listOf("3017620422003"), codes(" 3017620422003\n"))
    }

    @Test
    fun `UPC-E is expanded to UPC-A for every compression pattern`() {
        val expected = mapOf(
            "04963406" to "049000006346", "01234514" to "012100003454", "01234523" to "012200003453",
            "01234531" to "012300000451", "01234543" to "012340000053", "01234558" to "012345000058",
            "01234596" to "012345000096", "11234562" to "112345000062",
        )
        for ((printed, full) in expected) assertTrue("$printed ${codes(printed)}", full in codes(printed))
    }

    @Test
    fun `a code only UPC-E allows is read in full first, one EAN-8 also allows as printed first`() {
        assertEquals(listOf("049000006346", "04963406"), codes("04963406"))
        assertEquals(listOf("02190105", "021000009015"), codes("02190105"))
        assertEquals("EAN-8 only", listOf("00558600"), codes("00558600"))
    }

    @Test
    fun `a wrong check digit is refused`() {
        for (c in listOf("3017620422004", "96385075", "049000006345", "10012345678901", "04963407")) {
            assertEquals(c, emptyList<String>(), codes(c))
        }
    }

    @Test
    fun `other lengths and characters are refused`() {
        for (c in listOf("", "12", "4006381", "123456789", "https://example.com", "301762042200X", "00000000", "-4963406")) {
            assertEquals(c, emptyList<String>(), codes(c))
        }
        val arabicDigits = "\u0663\u0660\u0661\u0667\u0666\u0662\u0660\u0664\u0662\u0662\u0660\u0660\u0663"
        assertEquals(emptyList<String>(), codes(arabicDigits))
    }

    @Test
    fun `the same product scanned in different forms shares a cache key`() {
        for (c in listOf("04963406", "049000006346", "0049000006346", "00049000006346")) {
            assertEquals(c, "0049000006346", Barcode.readings(c).first().cacheKey)
        }
        assertEquals("96385074", Barcode.readings("96385074").single().cacheKey)
        assertEquals("10012345678902", Barcode.readings("10012345678902").single().cacheKey)
    }
}
