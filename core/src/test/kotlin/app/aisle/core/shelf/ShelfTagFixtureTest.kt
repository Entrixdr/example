package app.aisle.core.shelf

import org.junit.Test
import java.io.File

class ShelfTagFixtureTest {
    @Test fun report() {
        val log = File("build/shelf-report.txt").apply { writeText("") }
        val scores = TagTruth.photos.map { TagTruth.score(it, log) }
        for (s in scores) log.appendText(s.toString() + "\n")
        fun sum(f: (PhotoScore) -> Int) = scores.sumOf(f)
        log.appendText("TOTAL found ${sum { it.found }}/${sum { it.counted }} good ${sum { it.foundGood }}; tags ${sum { it.tags }} wrong ${sum { it.wrong }}; good ${sum { it.good }} wrong ${sum { it.wrongGood }}; " +
            "size ${sum { it.sizesRight }}/${sum { it.sizes }} unit ${sum { it.unitPricesRight }}/${sum { it.unitPrices }} name ${sum { it.namesRight }}/${sum { it.names }}\n")
    }
}
