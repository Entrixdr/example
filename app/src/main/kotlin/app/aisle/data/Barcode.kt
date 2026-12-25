package app.aisle.data

/** A retail barcode with a valid check digit. UPC-E is held expanded to UPC-A. */
internal class Barcode private constructor(val code: String) {
    /** The same for every way of writing one product number: UPC-A is EAN-13 with a leading zero. */
    val cacheKey: String = if (code.length == 8) code else code.trimStart('0').padStart(13, '0')

    companion object {
        fun parse(raw: String): Barcode? {
            val s = raw.trim()
            if (s.any { it !in '0'..'9' } || s.all { it == '0' }) return null
            return when (s.length) {
                8 -> eightDigits(s)
                12, 13, 14 -> s.takeIf(::checkDigitIsValid)
                else -> null
            }?.let(::Barcode)
        }

        /**
         * EAN-8 and UPC-E are both eight digits, and one in ten codes is valid as both. EAN-8 numbers starting with 0
         * are only used inside single stores, so there UPC-E wins.
         */
        private fun eightDigits(s: String): String? {
            val ean8 = s.takeIf(::checkDigitIsValid)
            val upcA = s.takeIf { it[0] == '0' || it[0] == '1' }?.let(::expandUpcE)?.takeIf(::checkDigitIsValid)
            return if (s[0] == '0') upcA ?: ean8 else ean8 ?: upcA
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
