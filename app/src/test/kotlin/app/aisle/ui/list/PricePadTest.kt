package app.aisle.ui.list

import app.aisle.core.MultiBuy
import app.aisle.data.ListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PricePadTest {
    private fun item(price: Long? = null, offer: MultiBuy? = null, remembered: Boolean = price != null) =
        ListItem(7, "Milk", "milk", 1, price, offer, remembered, 1, 0, null)

    private fun PricePad.type(digits: String) = digits.fold(this) { pad, d -> pad.digit(d.digitToInt()) }

    @Test
    fun `digits fill in from the right like on a till`() {
        val pad = PricePad.of(item())
        assertNull(pad.amount)
        assertEquals(1L, pad.type("1").amount)
        assertEquals(120L, pad.type("120").amount)
    }

    @Test
    fun `typing replaces the price that was filled in`() {
        val pad = PricePad.of(item(price = 175))
        assertEquals(175L, pad.amount)
        assertEquals(3L, pad.type("3").amount)
        assertEquals(320L, pad.type("320").amount)
    }

    @Test
    fun `delete clears a filled in price at once and typed digits one by one`() {
        val pad = PricePad.of(item(price = 175))
        assertNull(pad.erase().amount)
        assertEquals(32L, pad.type("320").erase().amount)
        assertNull(pad.type("3").erase().amount)
        assertNull(PricePad.of(item()).erase().amount)
    }

    @Test
    fun `digits beyond what groceries cost are ignored`() {
        val full = PricePad.of(item()).type("99999")
        assertEquals(99_999L, full.amount)
        assertSame(full, full.digit(9))
    }

    @Test
    fun `accepting the filled in price saves it`() {
        assertEquals(PadResult.Price(175), PricePad.of(item(price = 175)).result(item(price = 175)))
        assertEquals(PadResult.Price(320), PricePad.of(item(price = 175)).type("320").result(item(price = 175)))
    }

    @Test
    fun `an empty pad has nothing to save unless there was a price to remove`() {
        assertNull(PricePad.of(item()).result(item()))
        assertNull(PricePad.of(item()).type("0").result(item()))
        assertEquals(PadResult.RemovePrice, PricePad.of(item(price = 175)).erase().result(item(price = 175)))
    }

    @Test
    fun `an offer is a count and a total, typed on the same keys`() {
        val pad = PricePad.of(item(price = 175)).toggleOffer()
        assertNull(pad.amount)
        assertNull(pad.result(item(price = 175)))
        assertEquals(PadResult.Offer(MultiBuy(2, 300)), pad.type("300").result(item(price = 175)))
        assertEquals(PadResult.Offer(MultiBuy(3, 500)), pad.moreForOffer().type("500").result(item(price = 175)))
        assertEquals(2, pad.fewerForOffer().offerCount)
    }

    @Test
    fun `a single price typed before the offer is saved with it, but not one that was only filled in`() {
        assertEquals(PadResult.Offer(MultiBuy(2, 300), 175), PricePad.of(item()).type("175").toggleOffer().type("300").result(item()))
        assertEquals(PadResult.Offer(MultiBuy(2, 300), null), PricePad.of(item()).type("0").toggleOffer().type("300").result(item()))
        val filledIn = PricePad.of(item(price = 175)).toggleOffer().type("300")
        assertEquals(PadResult.Offer(MultiBuy(2, 300), null), filledIn.result(item(price = 175)))
    }

    @Test
    fun `going back to one price keeps what was typed for the offer`() {
        val pad = PricePad.of(item(price = 175)).toggleOffer().type("300").toggleOffer()
        assertEquals(175L, pad.amount)
        assertEquals(300L, pad.toggleOffer().amount)
    }

    @Test
    fun `an offer seen on the shelf opens as an offer and can be removed`() {
        val withOffer = item(price = 175, offer = MultiBuy(2, 300), remembered = false)
        val pad = PricePad.of(withOffer)
        assertEquals(true, pad.isOffer)
        assertEquals(300L, pad.amount)
        assertEquals(PadResult.RemoveOffer, pad.erase().result(withOffer))
        assertEquals(175L, pad.toggleOffer().amount)
    }

    @Test
    fun `only what was typed counts when the user moves on without saving`() {
        assertNull(PricePad.of(item(price = 175)).typedResult(item(price = 175)))
        assertNull(PricePad.of(item(price = 175)).erase().typedResult(item(price = 175)))
        assertEquals(PadResult.Price(320), PricePad.of(item(price = 175)).type("320").typedResult(item(price = 175)))
    }

    @Test
    fun `a price that was typed is kept when the user looks at the offer and moves on`() {
        val typed = PricePad.of(item(price = 175)).type("320").toggleOffer()
        assertEquals(PadResult.Price(320), typed.typedResult(item(price = 175)))
        assertEquals(PadResult.Price(320), typed.type("5").erase().typedResult(item(price = 175)))
        assertEquals(PadResult.Offer(MultiBuy(2, 500), 320), typed.type("500").typedResult(item(price = 175)))
        assertNull("nothing was typed", PricePad.of(item(price = 175)).toggleOffer().typedResult(item(price = 175)))
        val withOffer = item(price = 175, offer = MultiBuy(2, 300))
        assertEquals(
            "the offer stays", PadResult.Offer(MultiBuy(2, 300), 180),
            PricePad.of(withOffer).toggleOffer().type("180").toggleOffer().typedResult(withOffer),
        )
        assertNull(PricePad.of(withOffer).toggleOffer().toggleOffer().typedResult(withOffer))
    }
}
