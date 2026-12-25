package app.aisle.ui.list

import org.junit.Assert.assertEquals
import org.junit.Test

class ItemEntryTest {
    private fun read(text: String) = ItemEntry.read(text).map { it.quantity to it.name }

    private fun assertReads(text: String, vararg expected: Pair<Int, String>) = assertEquals(text, expected.toList(), read(text))

    @Test
    fun `a plain name is one item, written with a capital`() {
        assertReads("milk", 1 to "Milk")
        assertReads("  semi skimmed milk ", 1 to "Semi skimmed milk")
        assertReads("HP sauce", 1 to "HP sauce")
    }

    @Test
    fun `a number in front or an x behind sets the quantity`() {
        assertReads("2 milk", 2 to "Milk")
        assertReads("2x milk", 2 to "Milk")
        assertReads("2 x milk", 2 to "Milk")
        assertReads("milk x2", 2 to "Milk")
        assertReads("milk x 2", 2 to "Milk")
        assertReads("milk ×3", 3 to "Milk")
        assertReads("milk 2x", 2 to "Milk")
    }

    @Test
    fun `numbers that belong to the name stay in it`() {
        for (name in listOf(
            "2 pints milk", "500 g mince", "2 litre squash", "4 pack crisps", "7 up", "3 in 1 coffee", "5 a day bar", "0 sugar cola",
            "2% milk", "500g mince", "6 x 330ml cola", "4 x 125g yogurt", "00 flour", "100 tea bags", "Vitamin B 12",
            "80 tea bags", "9 toilet rolls", "10 fish fingers", "24 cans of cola",
        )) {
            assertReads(name, 1 to name)
        }
    }

    @Test
    fun `a box of eggs is one thing to buy`() {
        assertReads("6 eggs", 1 to "6 eggs")
        assertReads("12 free range eggs", 1 to "12 free range eggs")
        assertReads("2 eggs", 2 to "Eggs")
        assertReads("eggs x2", 2 to "Eggs")
    }

    @Test
    fun `a number that can only be the size of a pack is not a quantity, unless an x says so`() {
        assertReads("6 rolls", 1 to "6 rolls")
        assertReads("8 baby wipes", 1 to "8 baby wipes")
        assertReads("2 toilet rolls", 2 to "Toilet rolls")
        assertReads("12 yogurts", 12 to "Yogurts")
        assertReads("6 bags of crisps", 6 to "Bags of crisps")
        assertReads("6 boxes of eggs", 6 to "Boxes of eggs")
        assertReads("8 packs of fish fingers", 8 to "Packs of fish fingers")
        assertReads("80 x tea bags", 80 to "Tea bags")
        assertReads("tea bags x80", 80 to "Tea bags")
        assertReads("9x toilet rolls", 9 to "Toilet rolls")
    }

    @Test
    fun `a suggestion that was started with the size of a pack is one pack, as if it was typed to the end`() {
        assertEquals(Entry("10 Fish fingers", 1), ItemEntry.completed("10 f", "Fish fingers"))
        assertEquals(Entry("12 Eggs", 1), ItemEntry.completed("milk, 12 e", "Eggs"))
        assertEquals(Entry("6 eggs", 1), ItemEntry.completed("6 eggs", "6 eggs"))
        assertEquals(Entry("6 eggs", 2), ItemEntry.completed("6 eggs x2", "6 eggs"))
        assertEquals(Entry("12 eggs", 6), ItemEntry.completed("6 e", "12 eggs"))
        assertEquals(Entry("Fish fingers", 2), ItemEntry.completed("2 f", "Fish fingers"))
        assertEquals(Entry("Fish fingers", 10), ItemEntry.completed("10 x f", "Fish fingers"))
        assertEquals(Entry("Yogurts", 12), ItemEntry.completed("12 y", "Yogurts"))
        assertEquals("not five spice", Entry("Spice mix", 5), ItemEntry.completed("5 s", "Spice mix"))
        assertEquals(Entry("Milk", 1), ItemEntry.completed("mi", "Milk"))
    }

    @Test
    fun `commas and lines separate items`() {
        assertReads("milk, 2 bread,eggs", 1 to "Milk", 2 to "Bread", 1 to "Eggs")
        assertReads("milk\nbread\r\n\n eggs x2\n", 1 to "Milk", 1 to "Bread", 2 to "Eggs")
        assertReads("1,5 l cola", 1 to "1,5 l cola")
    }

    @Test
    fun `bullets, numbers and boxes of a pasted list are dropped`() {
        assertReads(
            "- milk\n* bread\n• 2 butter\n1. jam\n2) tea\n[ ] rice\n[x] pasta\n☐ salt\n---",
            1 to "Milk", 1 to "Bread", 2 to "Butter", 1 to "Jam", 1 to "Tea", 1 to "Rice", 1 to "Pasta", 1 to "Salt",
        )
    }

    @Test
    fun `text without anything to buy in it gives nothing`() {
        for (blank in listOf("", "   ", ",,", "\n\n", "\u200B", " - ")) assertReads(blank)
    }

    @Test
    fun `the last piece is what is being typed now`() {
        assertEquals(Entry("mi", 1), ItemEntry.current("mi"))
        assertEquals(Entry("mi", 2), ItemEntry.current("2 mi"))
        assertEquals(Entry("bre", 1), ItemEntry.current("milk, bre"))
        assertEquals(Entry("", 1), ItemEntry.current("milk, "))
        assertEquals(Entry("", 1), ItemEntry.current(""))
    }
}
