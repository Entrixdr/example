package app.aisle.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpellingsTest {
    private val spellings = Spellings()
    private fun find(read: String, vararg names: String) = spellings.find(read, names.toList())

    @Test fun `a slip of the reader is the product that is there already`() {
        assertEquals("Alpro Coconut Yogurt", find("Algro Coconut Yogurt", "Yakult Light", "Alpro Coconut Yogurt"))
        assertEquals("Plain flour 1.5kg", find("PLAIN FLOUR", "Plain flour 1.5kg"))
    }

    @Test fun `the same name comes before one that only looks like it`() {
        assertEquals("Algro Coconut Yogurt", find("Algro coconut yogurt", "Alpro Coconut Yogurt", "Algro Coconut Yogurt"))
    }

    @Test fun `another kind of the same thing is another product`() {
        assertNull(find("Yakult Light", "Yakult Original"))
        assertNull(find("Unsalted butter", "Salted butter"))
        assertNull(find("Baked Beans 200g", "Baked Beans 415g"))
        assertNull(find("Jam"))
        assertNull(find("", "Jam"))
    }
}
