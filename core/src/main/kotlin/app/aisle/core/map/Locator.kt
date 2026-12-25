package app.aisle.core.map

import app.aisle.core.itemKey
import app.aisle.core.trip.Category

/** Finds list items on [map]. Remembers what it read, so use one instance for a whole list. */
internal class Locator(map: StoreMap) {
    private val names = ProductNames()
    private val sectionOf = HashMap<String, MapSection>().apply {
        for (section in map.sections) for (product in section.products) putIfAbsent(product.itemKey, section)
    }
    private val shelves by lazy { map.sections.map { section -> Shelf(section, section.products.map { names.read(it.name, it.itemKey) }) } }

    fun locate(item: String): Whereabouts? {
        val key = itemKey(item)
        (sectionOf[item] ?: sectionOf[key])?.let { return Whereabouts.Seen(it.id) }
        if (key.isEmpty()) return null

        val wanted = names.read(key)
        val category = Kinds.categoryOf(wanted)
        shelves.firstOrNull { shelf -> shelf.names.any { names.sameProduct(wanted, it) } }?.let { return Whereabouts.Seen(it.section.id) }
        if (wanted.shapes.isEmpty()) return null
        shelves.filter { shelf -> shelf.names.any { names.isCutOff(wanted, it) } }.singleOrNull()?.let { return Whereabouts.Seen(it.section.id) }

        val holding = shelves.map { it to it.matches(wanted, category) }.filter { it.second > 0 }
        holding.maxByOrNull { it.second }?.let { return Whereabouts.Seen(it.first.section.id) }

        if (category == null) return null
        return shelves.filter { it.section.category == category }
            .maxWithOrNull(compareBy({ it.sharing(wanted) }, { !it.section.isStale }, { it.section.products.size }))
            ?.let { Whereabouts.Likely(it.section.id) }
    }

    private class Shelf(val section: MapSection, val names: List<Reading>) {
        /** How often things were seen here that [wanted] is a plainer name for. */
        fun matches(wanted: Reading, category: Category?): Int {
            return names.indices.filter { stands(wanted, category, names[it], section.category) }.sumOf { section.products[it].timesSeen }
        }

        /** How many things here are of the same sort. */
        fun sharing(wanted: Reading): Int {
            val kind = Kinds.of(wanted)
            return names.count { wanted.shapes.last() in it.shapes || kind != null && kind == Kinds.of(it) }
        }
    }

    companion object {
        /**
         * "Milk" stands for "Semi Skimmed Milk 2L", but not for "Milk Chocolate" and not for "Milk Frother". Every word on the
         * list has to be in the product's name, and the product has to be that thing and not only have it in its name.
         */
        fun stands(wanted: Reading, category: Category?, product: Reading, shelf: Category?): Boolean {
            if (wanted.shapes.isEmpty() || !product.shapes.containsAll(wanted.shapes)) return false
            val kind = Kinds.of(wanted)
            val productKind = Kinds.of(product)
            val own = Kinds.categoryOf(product)
            if (category != null && own != null && category != own) return false
            if (kind != null && productKind != null) return kind == productKind
            // An unknown name among things of another category is more likely to be one of them than what it sounds like.
            if (!Places.alike(category, shelf)) return false
            if (category != null && own != null) return true
            if (category != own) return product.shapes.last() == wanted.shapes.last()
            return product.shapes.last() == wanted.shapes.last() || isBrandOf(wanted, product)
        }

        /** "Kelloggs Krave Choc Hazelnut" for "Kelloggs Krave": two words of a name are too much to be a coincidence. */
        private fun isBrandOf(wanted: Reading, product: Reading): Boolean =
            wanted.shapes.size >= 2 && product.shapes.windowed(wanted.shapes.size).any { it == wanted.shapes }
    }
}
