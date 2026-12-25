package app.aisle.data

/** One reading of a scanned retail barcode whose check digit is valid. */
internal class Barcode private constructor(val code: String) {
    /** The same for UPC-A, EAN-13 and GTIN-14 forms of one number: they differ only in leading zeros. */
    val cacheKey: String = if (code.length == 8) code else code.trimStart('0').padStart(13, '0')

    /** Numbers set aside for shops to use as they like. Eight-digit ones are not: discounters sell own brands under 2. */
    val isPrintedInShop: Boolean = cacheKey.length == 13 && (cacheKey.startsWith("2") || cacheKey.startsWith("02"))

    companion object {
        /** What [raw] can stand for, most likely first. Empty when it is not a barcode. */
        fun readings(raw: String): List<Barcode> {
            val s = raw.trim()
            if (s.any { it !in '0'..'9' } || s.all { it == '0' }) return emptyList()
            return when (s.length) {
                8 -> eightDigits(s)
                12, 13, 14 -> listOf(s).filter(::checkDigitIsValid)
                else -> emptyList()
            }.map(::Barcode)
        }

        /**
         * EAN-8 and UPC-E are both eight digits. For UPC-E ending in 5 to 9 before the check digit the two check
         * digits always agree, so the digits alone cannot tell: many store brands, such as Trader Joe's, use EAN-8
         * numbers starting with 0. Open Food Facts also lists many UPC-E products only under the eight printed digits.
         */
        private fun eightDigits(s: String): List<String> {
            val full = s.takeIf { it[0] == '0' || it[0] == '1' }?.let(::expandUpcE)?.takeIf(::checkDigitIsValid)
            return if (checkDigitIsValid(s)) listOfNotNull(s, full) else listOfNotNull(full, s.takeIf { full != null })
        }

        private fun expandUpcE(s: String): String {
            val d = s.substring(1, 7)
            val body = when (d[5]) {
                '0', '1', '2' -> d.take(2) + d[5] + "0000" + d.substring(2, 5)
                '3' -> d.take(3) + "00000" + d.substring(3, 5)
                '4' -> d.take(4) + "00000" + d[4]
                else -> d.take(5) + "0000" + d[5]
            }
            return s.take(1) + body + s.last()
        }

        private fun checkDigitIsValid(s: String): Boolean =
            s.reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 1 else 3 }.sum() % 10 == 0
    }
}
