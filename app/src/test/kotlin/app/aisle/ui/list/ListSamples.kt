package app.aisle.ui.list

import app.aisle.core.CartMath
import app.aisle.core.MultiBuy
import app.aisle.core.PricedItem
import app.aisle.data.ListItem
import app.aisle.data.Store
import app.aisle.data.keyOf

internal object Samples {
    val corner = Store(1, "Corner Shop")
    val barn = Store(2, "Big Barn", hasCard = true)

    fun item(
        id: Long,
        name: String,
        price: Long? = null,
        quantity: Int = 1,
        offer: MultiBuy? = null,
        remembered: Boolean = false,
        picked: Boolean = false,
    ) = ListItem(id, name, keyOf(name), quantity, price, offer, remembered, if (picked) id else null, id, null)

    val toGet = listOf(
        item(1, "Bananas", 95, remembered = true),
        item(2, "Soda farls", 135, quantity = 2, remembered = true),
        item(3, "Mince", 425, offer = MultiBuy(2, 700), quantity = 2),
        item(4, "Oat milk"),
        item(5, "Semi-skimmed milk", 165, remembered = true),
        item(6, "Washing-up liquid"),
        item(7, "Ice cream", 350, remembered = true),
    )
    val trolley = listOf(
        item(13, "Veda", 175, picked = true),
        item(12, "Potato bread", 120, quantity = 2, remembered = true, picked = true),
        item(11, "Courgettes", picked = true),
        item(10, "Chicken thighs", 1_250, picked = true),
    )

    fun ready(
        toGet: List<ListItem> = this.toGet,
        trolley: List<ListItem> = this.trolley,
        limit: Long? = 5_000,
        shop: Store = corner,
        shops: List<Store> = listOf(corner, barn),
    ) = ListState.Ready(
        shop = shop,
        shops = shops,
        toGet = toGet,
        trolley = trolley,
        totals = CartMath.totals(
            (toGet + trolley).map { PricedItem(it.quantity, it.priceCents, it.multiBuy, it.pickedAtMillis != null) }, limit,
        ),
    )

    fun ListState.Ready.withPad(item: ListItem, change: (PricePad) -> PricePad = { it }) =
        copy(pad = OpenPad(item, change(PricePad.of(item))))
}
