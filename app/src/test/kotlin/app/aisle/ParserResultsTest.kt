package app.aisle

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Keeps the file that ParsersOnPhoneTest compares a phone with up to date. */
@RunWith(RobolectricTestRunner::class)
class ParserResultsTest {
    /** After a change to a parser that was meant: check the new lines, then copy build/parser-results.txt over the old file. */
    @Test
    fun `the parsers read these texts as before`() {
        val now = ParserResults.now()
        File("build/parser-results.txt").apply { parentFile.mkdirs() }.writeText(now + "\n")
        assertEquals(ParserResults.expected, now)
    }
}
