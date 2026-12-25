package app.aisle.core.map

/** Everything ever noticed in one shop, added up, so that a year of it is not much more than the shop has products. */
data class EverSeen(val lines: List<Line>, val inViews: List<InView>) {
    /** One spelling in one aisle, or where nobody said which. The price and the view are those of the last time. */
    data class Line(
        val itemKey: String,
        val name: String,
        val priceCents: Long?,
        val aisle: Aisle?,
        val times: Int,
        val lastSeenAtMillis: Long,
        val viewId: Long?,
    )

    /** What was read in the views that the lines name, once for each spelling. */
    data class InView(val viewId: Long, val itemKey: String, val aisleId: Long?)
}
