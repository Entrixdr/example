package app.aisle.core.map

import app.aisle.core.itemKey

internal const val SECOND = 1_000L
internal const val MINUTE = 60 * SECOND
internal const val HOUR = 60 * MINUTE
internal const val DAY = 24 * HOUR
internal const val NOW = 20_000 * DAY

/** Writes a trip down the way it was walked. Each stop is a minute after the one before unless told otherwise. */
internal class TripWriter(private val start: Long) {
    private val sightings = ArrayList<Sighting>()
    private var at = start
    private var views = start
    private var aisle: Aisle? = null

    fun inAisle(aisle: Aisle, write: TripWriter.() -> Unit) {
        this.aisle = aisle
        write()
        this.aisle = null
    }

    fun pause(millis: Long) { at += millis }

    fun shelf(vararg names: String, after: Long = MINUTE, price: Long? = null) {
        at += after
        views++
        for (name in names) sightings += Sighting(itemKey(name), name, price, at, SightingSource.SHELF, views, aisle)
    }

    fun tick(vararg names: String, after: Long = MINUTE, price: Long? = null) = single(SightingSource.PICKED_UP, names, after, price)

    fun scan(vararg names: String, after: Long = MINUTE) = single(SightingSource.PRODUCT_SCAN, names, after, null)

    private fun single(source: SightingSource, names: Array<out String>, after: Long, price: Long?) {
        for (name in names) {
            at += after
            sightings += Sighting(itemKey(name), name, price, at, source, aisle = aisle.takeIf { source == SightingSource.PRODUCT_SCAN })
        }
    }

    fun trace() = TripTrace(start, sightings)
}

/** [weeksAgo] counts back from [NOW]; the trip ends well over three hours before it. */
internal fun trip(weeksAgo: Int, write: TripWriter.() -> Unit): TripTrace =
    TripWriter(NOW - weeksAgo * 7 * DAY - 5 * HOUR).apply(write).trace()

internal fun build(vararg trips: TripTrace): StoreMap = StoreMapper.build(trips.toList(), NOW)

internal fun StoreMap.labels() = sections.map { it.label }

internal fun StoreMap.contents() = sections.map { section -> section.products.map { it.name }.toSet() }

internal fun StoreMap.sectionOf(name: String): MapSection =
    sections.single { section -> section.products.any { it.name == name } }

internal val MILK = arrayOf("Dale Farm Semi Skimmed Milk 2L", "Dale Farm Whole Milk 1L", "Clonakilty Buttermilk", "Oatly Oat Milk")
internal val CHEESE = arrayOf("Cathedral City Mature Cheddar", "Dromona Mild Cheddar", "Galbani Mozzarella", "Coleraine Cheddar")
internal val CRISPS = arrayOf("Tayto Salted Crisps", "Walkers Prawn Crisps", "Hunky Dorys Crisps", "Kettle Sweet Chilli Crisps")
internal val BREAD = arrayOf("Hovis Wholemeal Bread", "Irwins Nutty Krust Bread", "Brennans White Bread", "Kingsmill Bread")
internal val FRUIT = arrayOf("Pink Lady Apples", "Fyffes Bananas", "Easy Peel Satsumas", "Conference Pears")
internal val DRINKS = arrayOf("Coca Cola Zero", "Club Orange Fizzy Drink", "Diet Pepsi", "Fanta Lemonade")
internal val MEATS = arrayOf("Turkey Fillet Steak", "Sirloin Steak", "Pork Chops", "Steak Mince")
