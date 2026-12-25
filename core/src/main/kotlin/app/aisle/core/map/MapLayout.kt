package app.aisle.core.map

data class PlacedSection(val section: MapSection, val column: Int, val row: Int)

object MapLayout {
    /**
     * Lays the sections along a winding path: row 0, nearest the door, runs left to right, the next row right to left.
     * Neighbours in walking order are always neighbours in the grid, so a new section can only push along the ones after it.
     */
    fun place(map: StoreMap, columns: Int): List<PlacedSection> {
        val width = maxOf(1, columns)
        return map.sections.mapIndexed { i, section ->
            val row = i / width
            val along = i % width
            PlacedSection(section, if (row % 2 == 0) along else width - 1 - along, row)
        }
    }
}
