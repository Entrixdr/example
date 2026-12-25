package app.aisle.core.map

import app.aisle.core.trip.Category

/** Names sections by what is in them, in the words on a shop's signs. Never uses the name of a single product. */
internal object Labels {
    private class Contents(val products: List<ProductNames.Product>) {
        val kinds: List<Map.Entry<String, Int>> = products.mapNotNull { Kinds.of(it.readings[0]) }.ranked()
        val categories: List<Map.Entry<Category, Int>> = products.mapNotNull { it.category }.ranked()

        /** Products that say anything about where they belong. */
        val telling = products.count { it.category != null || Kinds.of(it.readings[0]) != null }

        private fun <T : Comparable<T>> List<T>.ranked() =
            groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key }))

        fun sharesOf(word: String): Double = products.count { word in it.readings[0].words }.toDouble() / products.size
    }

    /** One label for each section, all different. [sections] are in walking order. */
    fun of(sections: List<List<ProductNames.Product>>): List<String> {
        val contents = sections.map(::Contents)
        val labels = contents.mapTo(ArrayList(), ::plainLabel)
        for (i in labels.indices) {
            val category = contents[i].categories.firstOrNull()?.key ?: continue
            val hasOthers = contents.indices.any { it != i && contents[it].categories.firstOrNull()?.key == category }
            if (labels[i] == sign(category) && hasOthers) mainKinds(contents[i])?.let { if (it !in labels) labels[i] = it }
        }
        for (retell in listOf(::mainKinds, ::mainKind)) {
            for (same in labels.indices.groupBy { labels[it] }.values) {
                if (same.size < 2) continue
                for (i in same) retell(contents[i])?.let { if (it !in labels) labels[i] = it }
            }
        }
        for ((label, same) in labels.indices.groupBy { labels[it] }) {
            if (same.size < 2) continue
            for (i in same) {
                val word = ownWord(contents[i], (same - i).map(contents::get)) ?: continue
                if ("$label ($word)" !in labels) labels[i] = "$label ($word)"
            }
            var number = 2
            for (i in same.filter { labels[it] == label }.drop(1)) {
                while ("$label $number" in labels) number++
                labels[i] = "$label $number"
            }
        }
        return labels
    }

    private fun plainLabel(contents: Contents): String {
        val kind = contents.kinds.firstOrNull()
        if (kind != null && kind.value * 4 >= contents.telling * 3 && kind.value * 3 >= contents.products.size) return kind.key
        if (kind != null) Kinds.department(contents.kinds, (contents.telling * 2 + 2) / 3)?.let { return it }
        val category = contents.categories.firstOrNull() ?: return kind?.key ?: sharedWord(contents) ?: "Other things"
        val categorised = contents.categories.sumOf { it.value }
        val second = contents.categories.getOrNull(1)
        val isMixed = second != null && category.value * 2 <= categorised && second.value * 4 >= categorised
        return if (isMixed) together(sign(category.key), sign(second.key)) else sign(category.key)
    }

    /** What a shop here writes over it. */
    private fun sign(category: Category): String = when (category) {
        Category.PRODUCE -> "Fruit and veg"
        Category.SEAFOOD -> "Fish"
        Category.CANNED -> "Tins and jars"
        Category.PERSONAL_CARE -> "Toiletries"
        Category.PET -> "Pets"
        else -> category.label
    }

    /** "Milk and cheese" */
    private fun mainKinds(contents: Contents): String? {
        val (first, second) = contents.kinds.take(2).takeIf { it.size == 2 } ?: return null
        val covers = (first.value + second.value) * 10 >= contents.telling * 6
        return if (covers && (second.value >= 2 || contents.products.size <= 4)) together(first.key, second.key) else null
    }

    private fun mainKind(contents: Contents): String? =
        contents.kinds.firstOrNull()?.takeIf { it.value >= 2 && it.value * 3 >= contents.telling }?.key

    /** "Milk and cheese", or "Cheese, butter and spreads" when one of them has an "and" of its own. */
    private fun together(first: String, second: String): String {
        val (short, long) = if (" and " in first && " and " !in second) second to first else first to second
        return short + (if (" and " in long) ", " else " and ") + long.replaceFirstChar(Char::lowercase)
    }

    /** A brand that most of this section carries and the [others] hardly do. */
    private fun ownWord(contents: Contents, others: List<Contents>): String? =
        sharedWord(contents) { word -> others.none { it.sharesOf(word) > 0.2 } }

    /** Text recognition does not make the same mistake on several different products, so a shared word was read right. */
    private fun sharedWord(contents: Contents, isWanted: (String) -> Boolean = { true }): String? {
        val counts = contents.products.flatMap { it.readings[0].words.distinct() }.groupingBy { it }.eachCount()
        val word = counts.entries
            .filter { (word, count) -> count >= 3 && count * 2 >= contents.products.size && word.length >= 4 && word.all(Char::isLetter) }
            .filter { (word) -> isWanted(word) }
            .minWithOrNull(compareBy({ -it.value }, { it.key }))?.key
        return word?.replaceFirstChar(Char::uppercase)
    }
}
