package app.aisle.ui.check

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarcodeGateTest {
    private var now = 0L
    private val gate = BarcodeGate { now }

    /** One frame, a tenth of a second after the one before. */
    private fun see(vararg codes: String): String? {
        now += 100
        return gate.see(codes.toList())
    }

    @Test
    fun `a barcode counts when it is read the same twice in a row`() {
        assertNull(see(BISCUITS))
        assertEquals(BISCUITS, see(BISCUITS))
    }

    @Test
    fun `two different readings do not count, and a frame without one does not start over`() {
        assertNull(see(BISCUITS))
        assertNull(see(COLA))
        assertNull(see(BISCUITS))
        assertNull(see())
        assertEquals(BISCUITS, see(BISCUITS))
    }

    @Test
    fun `the one that counted is ignored for as long as it is in view, however long its result was open`() {
        see(BISCUITS)
        assertEquals(BISCUITS, see(BISCUITS))
        now += 60_000
        repeat(20) { assertNull(see(BISCUITS)) }
    }

    @Test
    fun `losing it for a frame or two is not leaving the view`() {
        repeat(2) { see(BISCUITS) }
        repeat(5) {
            repeat(3) { assertNull(see()) }
            repeat(3) { assertNull(see(BISCUITS)) }
        }
    }

    @Test
    fun `it counts again once it has left the view`() {
        repeat(2) { see(BISCUITS) }
        repeat(10) { assertNull(see()) }
        assertNull(see(BISCUITS))
        assertEquals(BISCUITS, see(BISCUITS))
    }

    @Test
    fun `another product counts at once, and the first one again after it`() {
        repeat(2) { see(BISCUITS) }
        assertNull(see(COLA))
        assertEquals(COLA, see(COLA))
        assertNull(see(BISCUITS))
        assertEquals(BISCUITS, see(BISCUITS))
    }

    @Test
    fun `only the biggest one in view counts, not a packet behind it`() {
        repeat(2) { see(BISCUITS) }
        repeat(5) { assertNull(see(BISCUITS, COLA)) }
    }

    @Test
    fun `a barcode that was typed is not read off the packet right after`() {
        gate.show(BISCUITS)
        repeat(5) { assertNull(see(BISCUITS)) }
    }

    private companion object {
        const val BISCUITS = "5000168198491"
        const val COLA = "54491472"
    }
}
