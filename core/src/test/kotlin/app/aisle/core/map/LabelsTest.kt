package app.aisle.core.map

import app.aisle.core.itemKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelsTest {
    private fun labels(vararg sections: Array<out String>): List<String> {
        val names = ProductNames()
        return Labels.of(sections.map { section ->
            section.map { ProductNames.Product(itemKey(it), it, Kinds.categoryOf(names.read(it)), listOf(names.read(it))) }
        })
    }

    private fun label(vararg names: String) = labels(names).single()

    @Test fun `a shelf of one kind is named for it`() {
        assertEquals("Milk", label(*MILK))
        assertEquals("Cheese", label(*CHEESE))
        assertEquals("Crisps", label(*CRISPS))
        assertEquals("Butcher", label(*MEATS))
        assertEquals("Fruit", label(*FRUIT))
        assertEquals("Yogurts", label("Muller Corner Strawberry", "Activia Fig Yogurt", "Glenisk Natural Yoghurt", "Alpro Vanilla"))
        assertEquals("Biscuits", label("McVities Digestives", "Jacobs Cream Crackers", "Custard Creams"))
        assertEquals("Kitchen and loo roll", label("Andrex Toilet Roll 9 Pack", "Plenty Kitchen Roll", "Kleenex Tissues"))
        assertEquals("Milk", label("milk"))
        assertEquals("Crisps", label("Tayto Smoky Bacon", "Walkers Prawn Cocktail", "Kettle Chips Sea Salt"))
        assertEquals("Frozen chips", label("chips"))
        assertEquals("Juice and squash", label("squash"))
        assertEquals("Vegetables", label("butternut squash"))
        assertEquals("Beer and cider", label("Dry Irish Cider"))
        assertEquals("Biscuits", label("Walkers Shortbread"))
    }

    @Test fun `a mixed shelf is named for its department or category`() {
        assertEquals("Dairy", label(*MILK, *CHEESE))
        assertEquals("Fruit and veg", label(*FRUIT, "Maris Piper Potatoes", "Carrots 1kg", "Broccoli"))
        assertEquals("Butcher", label(*MEATS, "Denny Sausages", "Smoked Bacon"))
        assertEquals("Deli and dairy", label("Whole Milk", "Dromona Butter", "Cooked Ham", "Houmous"))
    }

    @Test fun `what differs tells two sections of one category apart`() {
        assertEquals(
            listOf("Tea and coffee", "Fizzy drinks"),
            labels(arrayOf("Punjana Tea Bags", "Nescafe Coffee", "Kenco Coffee"), DRINKS),
        )
        val alike = labels(
            arrayOf("Alpro Vanilla Yogurt", "Alpro Plain Yogurt", "Alpro Cherry Yogurt"),
            arrayOf("Yeo Lemon Yogurt", "Glenisk Natural Yogurt", "Onken Cherry Yogurt"),
        )
        assertEquals(listOf("Yogurts (Alpro)", "Yogurts"), alike)
        assertEquals(listOf("Crisps", "Bread", "Crisps 2"), labels(CRISPS, BREAD, CRISPS))
    }

    @Test fun `next to a fridge of milk, the other one is not just dairy`() {
        assertEquals(listOf("Milk", "Cheese, butter and spreads"), labels(MILK, CHEESE + arrayOf("Kerrygold Butter", "Lurpak Spreadable")))
        assertEquals(listOf("Fruit", "Bakery"), labels(FRUIT, arrayOf("Soda Farls", "Potato Bread", "Fruit Scones", "Apple Tart", "Caramel Squares", "Belfast Baps")))
    }

    @Test fun `a name that could not be read never becomes a label`() {
        for (names in listOf(arrayOf("Xq7 ZZkp"), arrayOf("Lkj Mnb", "Pqq Rst"), arrayOf("Qwrt")))
            assertEquals("Other things", label(*names))
        assertEquals(listOf("Other things", "Other things 2"), labels(arrayOf("Xq7 ZZkp"), arrayOf("Qwrt")))
        assertEquals("Glenveagh", label("Glenveagh Abc", "Glenveagh Def", "Glenveagh Ghi"))
    }

    @Test fun `labels are always different`() {
        val shelves = listOf(MILK, CHEESE, CRISPS, MILK, CHEESE + MILK, CRISPS, MILK + CRISPS, arrayOf("Milk 2"), arrayOf("Zz"), arrayOf("Yy"))
        val labels = labels(*shelves.toTypedArray())
        assertEquals(labels.toString(), labels.size, labels.toSet().size)
        assertTrue(labels.toString(), labels.all { it.isNotBlank() })
    }
}
