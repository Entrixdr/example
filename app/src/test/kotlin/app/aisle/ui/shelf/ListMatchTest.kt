package app.aisle.ui.shelf

import app.aisle.core.itemKey
import app.aisle.data.ListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListMatchTest {
    private fun items(vararg names: String, ticked: Set<String> = emptySet()) = names.mapIndexed { i, name ->
        ListItem(i + 1L, name, itemKey(name), 1, null, null, false, if (name in ticked) 5L else null, 0, null)
    }

    private fun match(tag: String, vararg list: String, ticked: Set<String> = emptySet()) = matchesOnList(tag, items(*list, ticked = ticked))

    @Test fun `the same name is the same thing`() {
        val m = match("RASPBERRY  jam", "Milk", "Raspberry jam", "Bread")
        assertEquals("Raspberry jam", m.same?.name)
        assertEquals(listOf("Milk", "Bread"), m.likely.map { it.name } + m.others.map { it.name })
    }

    @Test fun `a longer name on the tag is recognized when nothing else fits`() {
        assertEquals("Oat granola", match("Oat Crunchy Granola", "Milk", "Oat granola").same?.name)
    }

    @Test fun `a single loose word only suggests`() {
        val m = match("Oat Crunchy Granola", "Milk", "Granola", "Bleach")
        assertNull(m.same)
        assertEquals("Granola", m.likely.first().name)
        assertEquals(true, "Bleach" in m.others.map { it.name })
    }

    @Test fun `things of the same kind are suggested`() {
        val m = match("Mature Cheddar", "Bleach", "Yogurt")
        assertEquals(listOf("Yogurt"), m.likely.map { it.name })
        assertEquals(listOf("Bleach"), m.others.map { it.name })
    }

    @Test fun `what is in the trolley already is left out`() {
        val m = match("Raspberry jam", "Raspberry jam", "Milk", ticked = setOf("Raspberry jam"))
        assertNull(m.same)
        assertEquals(listOf("Milk"), m.likely.map { it.name } + m.others.map { it.name })
    }

    @Test fun `the same thing in the trolley is found, what is still to buy is not`() {
        val list = items("Raspberry jam", "Milk", "Oat granola", ticked = setOf("Raspberry jam", "Oat granola"))
        assertEquals(listOf("Raspberry jam"), sameInTrolley("RASPBERRY  jam", list).map { it.name })
        assertEquals(listOf("Oat granola"), sameInTrolley("Oat Crunchy Granola", list).map { it.name })
        assertEquals(emptyList<ListItem>(), sameInTrolley("Milk", list))
        assertEquals(emptyList<ListItem>(), sameInTrolley(" ", list))
    }

    @Test fun `without a name the whole list is on offer`() {
        assertEquals(ListMatches(others = listOf(ListOption(1, "Milk", 1), ListOption(2, "Bread", 1))), match(" ", "Milk", "Bread"))
    }
}
