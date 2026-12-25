package app.aisle.core.shelf

import app.aisle.core.Dimension
import app.aisle.core.PackSize
import app.aisle.core.SizeUnit
import app.aisle.core.UnitPrice

/** Reads package sizes and printed unit prices out of recognized tag text. Returns null rather than guess. */
object SizeParser {
    private const val UNIT_WORDS =
        "FL\\.?\\s*OZ|FLOZ|FLZ|FZ|W\\.?T\\.?\\s*OZ|WOZ|OZS?|OUNCES?|" +
            "KILOGRAMS?|KILOS?|KGS?|GRAMMES?|GRAMS?|GMS?|GRS?|G|LBS?|POUNDS?|" +
            "MILLILIT(?:RE|ER)S?|MLS?|CL|LIT(?:RE|ER)S?|LTRS?|LT|L|PINTS?|PT|QUARTS?|QT|GALLONS?|GAL|" +
            "COUNT|CT|PACKS?|PKS?|PCS?|PIECES?"
    private const val AMOUNT = "\\d+[ -]\\d/\\d|\\d/\\d|\\d{1,3}(?:,\\d{3})+|\\d*[.,]\\d+|\\d+"
    /** As printed on milk: "4 pints 2.272L". */
    internal const val BRITISH_PINT_ML = 568.0
    private const val UNIT_END = "(?![A-Z0-9])"

    private val sizePattern = Regex("(?:(?<=\\d[X×])|(?<![\\dA-Z.,/$€£¢-]))($AMOUNT)\\s*-?\\s*($UNIT_WORDS)$UNIT_END")
    private val casePrefix = Regex("(\\d+)-(?=[.,]?\\d)")
    private val timesBefore = Regex("(?<![\\d.,/])(\\d{1,3})\\s*[X×]\\s*$")
    private val packBefore = Regex("(?<![\\d.,/])(\\d{1,3})[\\s-]*(PACKS?|PKS?|CT|COUNT)\\.?[\\s,X/-]*$")
    /** "X 65ML" without a number in front is a pack whose count was not read. */
    private val timesWithoutCount = Regex("(?<!\\d)(?<!\\d\\s)(?<![A-Z])[X×]\\s*$")
    private val rejectBefore = Regex("(?:[$€£/]|\\bPER|\\bPAR|\\bPRO)\\s*$")
    private val ouncesAfter = Regex("^\\.?\\s*($AMOUNT)\\s*(?:OZS?|OUNCES?)$UNIT_END")

    private val unitPricePattern = Regex(
        "(?<![\\d.,/-])([$€£S]\\s*)?(\\d*[.,]\\d+|\\d+)\\s*(¢|CENTS?|C(?![A-Z])|P(?![A-Z])|€|\\$|£|EUR)?" +
            "(?:[\\s:]*UNIT\\s*PRICE)?\\s*(?:PER|PAR|PRO|/)\\s*(\\d+)?\\s*($UNIT_WORDS|EACH|EA)$UNIT_END",
    )

    /** "36 CT 2.65 OZ" states two sizes; weight or volume wins over the count. */
    fun parse(text: String): PackSize? = all(text).let { sizes ->
        sizes.firstOrNull { it.dimension != Dimension.COUNT } ?: sizes.firstOrNull()
    }

    /** Every size stated in [text], in reading order. */
    internal fun all(text: String): List<PackSize> {
        val source = withoutSinglePackPrefix(normalize(text))
        return sizePattern.findAll(source).mapNotNull { match ->
            val before = source.substring(0, match.range.first)
            val amount = amountOf(match.groupValues[1])
            val unit = unitOf(match.groupValues[2])
            if (amount == null || amount <= 0 || unit == null || rejectBefore.containsMatchIn(before) || timesWithoutCount.containsMatchIn(before)) return@mapNotNull null
            if (match.groupValues[2].startsWith("P") && unit.first == SizeUnit.ML && amount % 1.0 == 0.0) {
                return@mapNotNull PackSize(BRITISH_PINT_ML, SizeUnit.ML, amount.toInt() * (timesBefore.find(before)?.groupValues?.get(1)?.toInt() ?: 1))
            }
            combine(amount * unit.second, unit.first, before, source.substring(match.range.last + 1))
        }.toList()
    }

    fun parseUnitPrice(text: String): UnitPrice? {
        for (match in unitPricePattern.findAll(normalize(text))) {
            val (prefix, digits, suffix, per, unitText) = match.destructured
            val cents = centsOf(prefix.trim(), digits, suffix) ?: continue
            val (unit, factor) = if (unitText.startsWith("EA")) SizeUnit.COUNT to 1.0 else unitOf(unitText) ?: continue
            val quantity = (per.toDoubleOrNull() ?: 1.0) * factor
            if (cents > 0 && quantity > 0) return UnitPrice(cents, unit, quantity)
        }
        return null
    }

    /** Upper-cases and undoes the recognizer's usual slips between O and 0. */
    internal fun normalize(text: String): String = text.uppercase()
        .replace(Regex("(?<=\\d\\s?)0Z(?![A-Z0-9])"), "OZ")
        .replace(Regex("(?<=(?:PER|FL\\.?)\\s?)0Z(?![A-Z0-9])"), "OZ")
        .replace(Regex("(?<![A-Z0-9])O(?=[.,]\\d)"), "0")
        // "24s": how British packs state a count.
        .replace(Regex("(?<![\\dA-Z.,$€£/-])(\\d{1,3})'?S(?![A-Z0-9])"), "$1 PACK")

    private fun withoutSinglePackPrefix(text: String): String =
        casePrefix.replace(text) { m ->
            val isFraction = text.substring(m.range.last + 1).matches(Regex("^\\d/\\d.*"))
            if (m.groupValues[1] == "1" && !isFraction && !text.precededByDigit(m.range.first)) "" else m.value
        }

    private fun String.precededByDigit(index: Int) = index > 0 && this[index - 1].let { it.isLetterOrDigit() || it in ".,-/" }

    private fun combine(amount: Double, unit: SizeUnit, before: String, after: String): PackSize {
        timesBefore.find(before)?.let { return PackSize(amount, unit, it.groupValues[1].toInt().coerceAtLeast(1)) }
        packBefore.find(before)?.let {
            // "36 CT 2.65 OZ" gives the total weight; "12 CT 12 FL OZ" gives the size of each can.
            val countsPieces = it.groupValues[2].startsWith("C")
            if (unit.dimension != Dimension.COUNT && (!countsPieces || unit.dimension == Dimension.VOLUME)) {
                return PackSize(amount, unit, it.groupValues[1].toInt().coerceAtLeast(1))
            }
        }
        if (unit == SizeUnit.LB) {
            val ounces = ouncesAfter.find(after)?.let { amountOf(it.groupValues[1]) }
            if (ounces != null && ounces > 0 && ounces < 16) return PackSize(amount * 16 + ounces, SizeUnit.OZ)
        }
        return PackSize(amount, unit)
    }

    private fun amountOf(text: String): Double? {
        val fraction = Regex("(?:(\\d+)[ -])?(\\d)/(\\d)").matchEntire(text)
        if (fraction != null) {
            val top = fraction.groupValues[2].toInt()
            val bottom = fraction.groupValues[3].toInt()
            if (top == 0 || top >= bottom || bottom !in setOf(2, 3, 4, 8) || (top % 2 == 0 && bottom % 2 == 0)) return null
            return (fraction.groupValues[1].toDoubleOrNull() ?: 0.0) + top.toDouble() / bottom
        }
        val thousands = Regex("[1-9]\\d{0,2}(,\\d{3})+").matches(text)
        return (if (thousands) text.replace(",", "") else text.replace(',', '.')).toDoubleOrNull()
    }

    private fun unitOf(text: String): Pair<SizeUnit, Double>? = when (val t = text.replace(Regex("[\\s.]"), "")) {
        "OZ", "OZS", "OUNCE", "OUNCES", "WOZ", "WTOZ" -> SizeUnit.OZ to 1.0
        "FLOZ", "FLZ", "FZ" -> SizeUnit.FL_OZ to 1.0
        "CL" -> SizeUnit.ML to 10.0
        "COUNT", "CT" -> SizeUnit.COUNT to 1.0
        "QT" -> SizeUnit.QT to 1.0
        else -> when {
            t.startsWith("K") -> SizeUnit.KG to 1.0
            t.startsWith("GAL") -> SizeUnit.GAL to 1.0
            t.startsWith("G") -> SizeUnit.G to 1.0
            t.startsWith("LB") || t.startsWith("POUND") -> SizeUnit.LB to 1.0
            t.startsWith("M") -> SizeUnit.ML to 1.0
            t.startsWith("L") -> SizeUnit.L to 1.0
            t.startsWith("PINT") || t == "PT" -> SizeUnit.ML to BRITISH_PINT_ML
            t.startsWith("QUART") -> SizeUnit.QT to 1.0
            t.startsWith("P") -> SizeUnit.COUNT to 1.0
            else -> null
        }
    }

    /** Null when the point is missing and the amount could be read more than one way, as in "$5992". */
    private fun centsOf(prefix: String, digits: String, suffix: String): Double? {
        val value = digits.replace(',', '.').toDoubleOrNull() ?: return null
        val hasPoint = digits.any { it == '.' || it == ',' }
        val decimals = digits.substringAfterLast('.', digits.substringAfterLast(',', "")).length
        val inCents = suffix.startsWith("¢") || suffix.startsWith("C") || suffix == "P"
        val hasCurrency = prefix.isNotEmpty() || suffix in setOf("€", "$", "£", "EUR")
        return when {
            inCents -> value.takeIf { hasPoint || digits.length <= 2 }
            hasPoint && (hasCurrency || decimals >= 2) -> value * 100
            hasPoint -> value
            hasCurrency && prefix != "S" && digits.length <= 2 -> value * 100
            else -> null
        }
    }
}
