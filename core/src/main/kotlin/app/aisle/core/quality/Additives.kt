package app.aisle.core.quality

import java.util.Locale

object Additives {
    private val rowsByKey: Map<String, AdditiveRow> by lazy { ADDITIVE_ROWS.associateBy { it.key } }
    private val TAG = Regex("""(?:[a-z]{2}:)?(.*)""")
    private val NUMBER = Regex("""e[ -]?(\d{3,4})([a-h]?)([ivx]*)[a-z]*""")
    private val MODIFIED_STARCHES = 1401..1452

    /** Looks up an Open Food Facts additive tag such as "en:e330". Null when it does not name an additive. */
    fun find(tag: String): Additive? = rowForTag(tag)?.additive

    /** Additives named in English ingredient text, artificial ones first and otherwise in label order. */
    fun fromIngredients(text: String): List<Additive> = inOrder(IngredientScan(text).rows)

    internal fun inOrder(rows: List<AdditiveRow>): List<Additive> =
        rows.distinctBy { it.plainName }.map { it.additive }.sortedByDescending { it.isArtificial }

    internal fun row(key: String): AdditiveRow = rowsByKey.getValue(key)

    internal fun rowForTag(tag: String): AdditiveRow? {
        val name = TAG.matchEntire(tag.trim().lowercase(Locale.ROOT))?.groupValues?.get(1)?.trim().orEmpty()
        if (name.isEmpty()) return null
        rowsByKey[name.removePrefix("e")]?.let { if (name[0] == 'e' || !it.key[0].isDigit()) return it }
        val (number, letter, numeral) = NUMBER.matchEntire(name)?.destructured ?: return null
        return rowsByKey[number + letter + numeral]
            ?: rowsByKey[number + letter]
            ?: rowsByKey[number]
            ?: rowsByKey[MODIFIED_STARCH].takeIf { number.toInt() in MODIFIED_STARCHES }
            ?: AdditiveRow(number + letter, "E$number$letter", "food additive", false, emptyList())
    }
}
