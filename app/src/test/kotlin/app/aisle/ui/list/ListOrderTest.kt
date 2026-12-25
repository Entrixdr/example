package app.aisle.ui.list

import app.aisle.core.trip.FinishedTrip
import app.aisle.core.trip.Tick
import app.aisle.data.ActiveTrip
import app.aisle.data.ListItem
import app.aisle.data.Store
import app.aisle.data.keyOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ListOrderTest {
    private val shop = Store(1, "Corner Shop")
    private val history = listOf(walk("bananas", "bread", "milk", "ice cream"))

    private fun walk(vararg keys: String) =
        FinishedTrip(1_000_000, keys.mapIndexed { i, key -> Tick(key, 100_000L * i) })

    private fun item(id: Long, name: String, ticked: Boolean = false) =
        ListItem(id, name, keyOf(name), 1, null, null, false, if (ticked) id else null, id, null)

    private fun trip(vararg items: ListItem, id: Long = 1, store: Store = shop) = ActiveTrip(id, store, items.toList())

    private fun ListOrder.names(trip: ActiveTrip) = sorted(trip.items).map { it.name }

    @Test
    fun `items are put in walking order`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Milk"), item(3, "Bananas"))
        assertEquals(listOf("Bananas", "Milk", "Ice cream"), ListOrder().next(trip, history, 2_000_000).names(trip))
    }

    @Test
    fun `without history items stay in the order they were added`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Milk"))
        assertEquals(listOf("Ice cream", "Milk"), ListOrder().next(trip, emptyList(), 2_000_000).names(trip))
    }

    @Test
    fun `ticking, putting back and removing leave everything where it was`() {
        val before = trip(item(1, "Ice cream"), item(2, "Milk"), item(3, "Bananas"))
        val order = ListOrder().next(before, history, 2_000_000)
        val ticked = trip(item(1, "Ice cream"), item(2, "Milk", ticked = true), item(3, "Bananas"))
        assertSame(order, order.next(ticked, history, 2_000_000))
        val removed = trip(item(1, "Ice cream"), item(3, "Bananas"))
        assertSame(order, order.next(removed, history, 2_000_000))
        assertSame(order, order.next(before, history, 2_000_000))
    }

    @Test
    fun `adding, renaming, new history, another trip and another shop sort again`() {
        val trip = trip(item(1, "Ice cream"), item(2, "Milk"))
        val order = ListOrder().next(trip, history, 2_000_000)
        val added = trip(item(1, "Ice cream"), item(2, "Milk"), item(3, "Bananas"))
        assertEquals(listOf("Bananas", "Milk", "Ice cream"), order.next(added, history, 2_000_000).names(added))
        val renamed = trip(item(1, "Bread"), item(2, "Milk"))
        assertEquals(listOf("Bread", "Milk"), order.next(renamed, history, 2_000_000).names(renamed))
        val otherWay = listOf(walk("ice cream", "milk"))
        assertEquals(listOf("Ice cream", "Milk"), order.next(trip, otherWay, 2_000_000).names(trip))
        assertEquals(
            listOf("Ice cream", "Milk"),
            order.next(trip.copy(store = Store(2, "Big Barn")), emptyList(), 2_000_000).names(trip),
        )
    }

    @Test
    fun `the same thing on the list twice keeps both rows`() {
        val trip = trip(item(1, "Milk", ticked = true), item(2, "Bananas"), item(3, "Milk"))
        assertEquals(listOf(2L, 1L, 3L), ListOrder().next(trip, history, 2_000_000).sorted(trip.items).map { it.id })
    }
}
