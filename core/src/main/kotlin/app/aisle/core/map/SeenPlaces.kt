package app.aisle.core.map

/** Works out from everything ever seen which products there are and where each of them stands. */
internal class SeenPlaces(seen: EverSeen, names: ProductNames) {
    /** One aisle that a product was seen in. */
    class Place(val aisle: Aisle?, val lastSeenAtMillis: Long, val viewId: Long?)

    val products: List<ProductNames.Product>

    /** How often each product was seen, the newest place first. */
    val times: IntArray
    val places: List<List<Place>>

    /** The products read in a view in an aisle. */
    private val inView: Map<Pair<Long, Long?>, List<Int>>

    init {
        val lineOf = seen.lines.associateBy { it.itemKey }
        val read = seen.lines.map { ProductNames.Seen(it.itemKey, it.name, it.viewId ?: ALONE, it.priceCents, it.times) } +
            seen.inViews.mapNotNull { view -> lineOf[view.itemKey]?.let { ProductNames.Seen(it.itemKey, it.name, view.viewId, null, times = 0) } }
        val grouped = names.group(read)
        products = grouped.products
        val lines = seen.lines.groupBy { grouped.indexOfKey.getValue(it.itemKey) }
        times = IntArray(products.size) { p -> lines.getValue(p).sumOf { it.times } }
        inView = seen.inViews.mapNotNull { view -> grouped.indexOfKey[view.itemKey]?.let { (view.viewId to view.aisleId) to it } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.distinct() }
        places = products.indices.map { p ->
            lines.getValue(p).groupBy { it.aisle }.map { (aisle, there) ->
                val newest = there.maxBy { it.lastSeenAtMillis }
                Place(aisle, newest.lastSeenAtMillis, newest.viewId)
            }.sortedByDescending { it.lastSeenAtMillis }.let(::whereAisleIsKnown)
        }
    }

    /** What was read without an aisle says no more than the aisles do. Where it says less recently or more, see [mayHaveMoved]. */
    private fun whereAisleIsKnown(all: List<Place>): List<Place> = all.filter { it.aisle != null }.ifEmpty { all }

    /** Read together with [product] there, without other sizes and sorts of the same thing. */
    fun besideOf(product: Int, place: Place): List<Int> =
        place.viewId?.let { inView[it to place.aisle?.id] }.orEmpty().filter { it != product && !isVariant(it, product) }

    private fun isVariant(a: Int, b: Int) = products[a].readings[0].shapes.toSet() == products[b].readings[0].shapes.toSet()

    /** Those that tell most: things people know, that are often read here and still stand there. */
    fun namesBeside(product: Int, place: Place): List<String> {
        val best = besideOf(product, place).filter { places[it][0].aisle == place.aisle }
            .sortedWith(compareBy({ products[it].readings[0].kind == null }, { -times[it] }, { products[it].name.length }))
        val second = best.drop(1).firstOrNull { !isVariant(it, best[0]) }
        return listOfNotNull(best.firstOrNull(), second).map { products[it].name }
    }

    private val lastSeenIn: Map<Aisle, List<Long>> =
        places.flatten().mapNotNull { place -> place.aisle?.let { it to place.lastSeenAtMillis } }.groupBy({ it.first }, { it.second })

    /** Not seen for weeks, or someone went past since, read what stands beside it or most of the aisle, and did not see it. */
    fun mayHaveMoved(product: Int, place: Place, nowMillis: Long): Boolean {
        if (nowMillis - place.lastSeenAtMillis > LONG_AGO_MILLIS) return true
        val beside = besideOf(product, place)
        val again = beside.count { other ->
            places[other].any { it.aisle == place.aisle && Rounds.isApart(place.lastSeenAtMillis, it.lastSeenAtMillis) }
        }
        return again > 0 && again * 2 >= beside.size || isAisleReadAgain(place)
    }

    /**
     * Offers go together, and so does what stood where an aisle is laid out anew, and then none of those beside it is left to
     * tell. Less than half is enough, because every slip of the reader counts as one more product that is gone.
     */
    private fun isAisleReadAgain(place: Place): Boolean {
        val all = lastSeenIn[place.aisle].orEmpty()
        val again = all.count { Rounds.isApart(place.lastSeenAtMillis, it) }
        return again >= FEWEST_READ_AGAIN && again * 5 >= all.size * 2
    }

    private companion object {
        /** Products noticed by themselves were not side by side with anything. Ids of views start at 1. */
        const val ALONE = 0L
        const val FEWEST_READ_AGAIN = 5
        const val LONG_AGO_MILLIS = 6 * 7 * 24 * 60 * 60_000L
    }
}
