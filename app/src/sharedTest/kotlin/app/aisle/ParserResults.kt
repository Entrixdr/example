package app.aisle

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord
import app.aisle.core.PackSize
import app.aisle.core.UnitPrice
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Diet
import app.aisle.core.diet.DietChecker
import app.aisle.core.diet.DietProfile
import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.Verdict
import app.aisle.core.quality.ProductRater
import app.aisle.core.receipt.ReceiptParser
import app.aisle.core.shelf.ShelfTagParser
import app.aisle.core.shelf.SizeParser
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the parsers of `:core` make of real texts, one line each. Android has its own regular expressions, so the same
 * texts are read on the JVM and on a phone, and both must give `parsers/expected.txt`.
 */
object ParserResults {
    private val tags = listOf(
        "tag_uk12344_0", "tag_uk12376_0", "tag_uk12376_1", "tag_uk12710_0", "tag_uk7502_0", "tag_12376_0", "tag_12710_0",
        "tag_120492_0", "tag_47978_0", "tag_51044_0", "tag_65793_0", "tag_65794_0",
    )
    private val receipts = listOf("receipt_uk8106", "receipt_uk108097", "receipt_uk115161", "receipt_uk119908", "receipt_uk12346", "receipt_56083")
    private val everything = DietProfile(Allergen.entries.toSet(), Diet.entries.toSet(), setOf("palm oil"))

    val expected: String get() = resource("/parsers/expected.txt").trimEnd()

    fun now(): String = buildList {
        for (name in tags) for (tag in ShelfTagParser.parse(frame("/ocr/tags/$name.json"))) {
            add("$name: ${tag.name} | ${tag.priceCents} | ${tag.size?.text()} | ${tag.printedUnitPrice?.text()} | ${tag.multiBuy} | ${tag.memberPriceCents} | ${tag.quality}")
        }
        for (name in receipts) ReceiptParser.parse(frame("/ocr/receipts/$name.json")).let { receipt ->
            add("$name: ${receipt?.subtotalCents} | ${receipt?.taxCents} | ${receipt?.totalCents}")
            receipt?.lines?.forEach { add("  ${it.quantity} | ${it.name} | ${it.totalCents}") }
        }
        for (text in lines("/parsers/sizes.txt")) add("$text: ${SizeParser.parse(text)?.text()}")
        for (text in lines("/parsers/ingredients.txt")) {
            val facts = ProductFacts(barcode = null, name = "", ingredientsText = text, ingredientsLanguage = "en", nutrition = Nutrition(30.0, 1.6, 6.0, 4.0, 13.0))
            add("$text:")
            for (f in DietChecker.check(everything, facts).findings) if (f.verdict != Verdict.NOTHING_FOUND) add("  ${f.verdict} ${f.concern.label}: ${f.evidence}")
            val rating = ProductRater.rate(facts)
            add("  ${rating.artificial.level}: ${rating.artificial.additives.joinToString { it.name }}; ${rating.health.reasons.joinToString { it.text }}")
        }
    }.joinToString("\n")

    // Rounded, because the last digits of a Double are printed differently by some versions of Android.
    private fun PackSize.text() = "$packs x ${Math.round(amount * 1000)}/1000 $unit"
    private fun UnitPrice.text() = "${Math.round(cents * 1000)}/1000 per ${Math.round(per * 1000)}/1000 $unit"

    private fun lines(path: String) = resource(path).lines().filter { it.isNotBlank() }

    private fun resource(path: String): String =
        checkNotNull(ParserResults::class.java.getResourceAsStream(path)) { "$path is missing" }.use { it.reader().readText() }

    private fun frame(path: String): OcrFrame {
        val root = JSONObject(resource(path))
        return OcrFrame(root.getInt("width"), root.getInt("height"), root.getJSONArray("lines").objects().map { line ->
            OcrLine(line.getString("text"), line.box(), line.getJSONArray("words").objects().map { OcrWord(it.getString("text"), it.box()) })
        })
    }

    private fun JSONArray.objects() = List(length(), ::getJSONObject)

    private fun JSONObject.box() = getJSONArray("box").let { OcrBox(it.getInt(0), it.getInt(1), it.getInt(2), it.getInt(3)) }
}
