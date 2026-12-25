package app.aisle.core.map

import app.aisle.core.itemKey

/**
 * Tells whether something that was read on a shelf is known already under a slightly different name. Remembers the names it was
 * given, so keep one for a whole walk.
 */
class Spellings {
    private val names = ProductNames()
    private val readings = HashMap<String, Reading>()

    /** The one of [known] that [name] stands for, null when it is another product. In a big shop this is not for the main thread. */
    @Synchronized
    fun find(name: String, known: Collection<String>): String? {
        val key = itemKey(name)
        if (key.isEmpty()) return null
        if (readings.size > 2 * known.size + SPARE) readings.keys.retainAll(known.toSet())
        val read = reading(name)
        return known.firstOrNull { reading(it).key == key } ?: known.firstOrNull { names.sameProduct(read, reading(it)) }
    }

    private fun reading(name: String): Reading = readings.getOrPut(name) { names.read(name) }

    private companion object {
        /** Names that are kept although nobody asks for them any more. */
        const val SPARE = 1_000
    }
}
