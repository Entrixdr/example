package app.aisle.core.shelf

import app.aisle.core.OcrBox
import app.aisle.core.OcrFrame
import app.aisle.core.OcrLine
import app.aisle.core.OcrWord

/** Just enough JSON for the fixtures: objects, arrays, strings, numbers, true, false and null. */
internal class FixtureJson private constructor(private val text: String) {
    private var at = 0

    private fun value(): Any? {
        space()
        return when (val c = text[at]) {
            '{' -> buildMap {
                items('}') {
                    val key = string()
                    space()
                    check(text[at++] == ':') { "expected ':' at $at" }
                    put(key, value())
                }
            }
            '[' -> buildList { items(']') { add(value()) } }
            '"' -> string()
            else -> {
                val word = text.substring(at).takeWhile { it !in ",]} \n\r\t" }
                check(word.isNotEmpty()) { "unexpected '$c' at $at" }
                at += word.length
                when (word) {
                    "true" -> true
                    "false" -> false
                    "null" -> null
                    else -> word.toDouble()
                }
            }
        }
    }

    private fun items(end: Char, item: () -> Unit) {
        at++
        space()
        while (text[at] != end) {
            item()
            space()
            if (text[at] == ',') at++
            space()
        }
        at++
    }

    private fun string(): String {
        check(text[at++] == '"') { "expected a string at $at" }
        val out = StringBuilder()
        while (text[at] != '"') {
            val c = text[at++]
            if (c != '\\') out.append(c) else when (val e = text[at++]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'u' -> out.append(text.substring(at, at + 4).toInt(16).toChar()).also { at += 4 }
                else -> out.append(e)
            }
        }
        at++
        return out.toString()
    }

    private fun space() {
        while (at < text.length && text[at].isWhitespace()) at++
    }

    companion object {
        fun parse(text: String): Any? = FixtureJson(text).value()

        fun resource(path: String): Any? =
            parse(checkNotNull(FixtureJson::class.java.getResource(path)) { "missing fixture $path" }.readText())

        fun frame(path: String): OcrFrame {
            val root = resource(path).asMap()
            return OcrFrame(root["width"].asInt(), root["height"].asInt(), root["lines"].asList().map { line ->
                val l = line.asMap()
                OcrLine(l["text"] as String, l["box"].asBox(), l["words"].asList().map { w ->
                    OcrWord(w.asMap()["text"] as String, w.asMap()["box"].asBox())
                })
            })
        }
    }
}

@Suppress("UNCHECKED_CAST")
internal fun Any?.asMap() = this as Map<String, Any?>

internal fun Any?.asList() = this as List<*>

internal fun Any?.asInt() = (this as Double).toInt()

internal fun Any?.asBox() = asList().map { it.asInt() }.let { (l, t, r, b) -> OcrBox(l, t, r, b) }
