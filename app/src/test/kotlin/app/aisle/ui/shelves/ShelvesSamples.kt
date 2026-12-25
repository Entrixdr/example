package app.aisle.ui.shelves

import app.aisle.core.map.Aisle
import app.aisle.data.FailReason
import app.aisle.ui.aisles.AisleActions
import app.aisle.ui.aisles.AisleChoice

/** Halfway through Aisle 4, with one of everything that can be in the list. */
internal object Walk {
    val aisles = listOf(Aisle(1, "Aisle 3"), Aisle(2, "Aisle 4"), Aisle(3, "Aisle 5"), Aisle(4, "Freezers"))
    private val here = AisleChoice(aisles[1], aisles, next = "Aisle 5", hasShop = true, isKnown = true)

    fun product(name: String, status: FindStatus = FindStatus.NEW, aisle: Aisle? = aisles[1], isWaiting: Boolean = false) =
        Find.Product(name, aisle?.name, status, isWaiting, name.lowercase(), aisle?.id, 0)

    fun barcode(digits: String, lookUp: LookUp = LookUp(), aisle: Aisle? = aisles[1], isWaiting: Boolean = false) =
        Find.Unnamed(digits, aisle?.name, lookUp, isWaiting, aisle?.id, 0)

    val finds = listOf(
        product("Cornflour"),
        barcode("4006381333931"),
        product("Homemade Style Self Raising Flour with Baking Powder"),
        product("Golden Caster Sugar", FindStatus.KNOWN),
        product("Bicrbonte of Sda", FindStatus.TAKEN_BACK),
        product("Vanilla Extract"),
        product("Chopped Tomatoes", aisle = aisles[0]),
        product("Tomato Puree", aisle = aisles[0]),
    )

    val start = ShelvesState(ShelvesPage.SHELVES, here)
    val halfway = start.copy(finds = finds, addedHere = 14, hint = null)
    val lookUps = halfway.copy(
        finds = listOf(
            barcode("4006381333931", LookUp(isRunning = true)),
            barcode("5000168198491", LookUp(isNotListed = true)),
            barcode("5099874124207", LookUp(failure = FailReason.OFFLINE)),
        ),
        addedHere = 0,
    )
    val walkedOn = halfway.copy(
        aisle = here.copy(question = aisles[2]),
        finds = listOf(product("Digestive Biscuits", aisle = null, isWaiting = true), product("Cream Crackers", aisle = null, isWaiting = true)) + finds,
    )
    val withoutAisle = halfway.copy(aisle = here.copy(aisle = null), finds = listOf(product("Cornflour", aisle = null)), addedHere = 1)
}

internal class Taps : ShelvesActions, AisleActions {
    val done = mutableListOf<String>()

    override fun nameShop(name: String) { done += "shop $name" }
    override fun open(sheet: ShelvesSheet?) { done += "open $sheet" }
    override fun type(name: String) { done += "type $name" }
    override fun changeName(sheet: ShelvesSheet.ChangeName, name: String) { done += "${sheet.name} is $name" }
    override fun nameBarcode(digits: String, name: String) { done += "$digits is $name" }
    override fun lookUp(digits: String) { done += "look up $digits" }
    override fun takeBack(find: Find) { done += "take back ${find.id}" }
    override fun putBack(find: Find.Product) { done += "put back ${find.name}" }
    override fun typeOnly(isTypingOnly: Boolean) { done += "type only $isTypingOnly" }
    override fun moveTogether(isYes: Boolean) { done += "together $isYes" }
    override fun tryAgain() { done += "try again" }
    override fun notSavedSeen() { done += "not saved" }

    override fun open() { done += "aisles" }
    override fun close() { done += "close" }
    override fun choose(aisle: Aisle) { done += "to ${aisle.name}" }
    override fun goTo(name: String) { done += "to $name" }
    override fun leaveOut() { done += "leave out" }
    override fun movedOn() { done += "moved on" }
    override fun stillHere() { done += "still here" }
}
