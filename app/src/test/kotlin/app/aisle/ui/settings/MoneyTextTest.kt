package app.aisle.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTextTest {
    @Test
    fun `amounts are read the way people type them`() {
        for ((text, cents) in mapOf(
            "50" to 5_000L, "£50" to 5_000L, "49.50" to 4_950L, "49.5" to 4_950L, "49,50" to 4_950L, " € 7 " to 700L,
            "1,200" to 120_000L, "1,200.50" to 120_050L, "50." to 5_000L, "0.99" to 99L,
        )) {
            assertEquals(text, cents, centsFrom(text))
        }
    }

    @Test
    fun `what is not an amount above zero is refused`() {
        for (text in listOf("", " ", "0", "0.00", "fifty", "-5", "4.999", "1.2.3", ".", "12345678")) assertNull(text, centsFrom(text))
    }
}
