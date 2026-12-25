package app.aisle.core.shelf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the parser makes of real photos, compared with what a person reads on them. */
class ShelfTagFixtureTest {
    private val scores = TagTruth.photos.sorted().map(TagTruth::score)
    private val british = scores.filter { "_uk" in it.photo || it.photo in setOf("tag_12376_0", "tag_12710_0") }

    @Test fun `no certain price is wrong on any photo`() {
        for (s in scores) assertEquals(s.photo, 0, s.wrongGood)
    }

    @Test fun `a doubtful price is wrong only where the recognizer misread its digits`() {
        // tag_125749_0: $1.99 was recognized as "499".
        assertEquals(listOf("tag_125749_0" to 1), scores.filter { it.wrong > 0 }.map { it.photo to it.wrong })
    }

    @Test fun `with another recognizer no certain price is wrong either`() {
        val other = TagTruth.otherPhotos.map { TagTruth.score(it, "/ocr/tags/other") }
        assertEquals(13, other.size)
        for (s in other) assertEquals(s.photo, 0, s.wrongGood)
    }

    @Test fun `every size and unit price on a certain tag is right`() {
        for (photo in TagTruth.photos) {
            val truth = TagTruth.of(photo)
            for (tag in ShelfTagParser.parse(FixtureJson.frame("/ocr/tags/$photo.json"))) {
                val t = TagTruth.match(tag, truth)
                if (tag.quality != ReadQuality.GOOD || t == null) continue
                if (tag.size != null && t.size != null) assertTrue("$photo $tag", TagTruth.rightSize(tag, t))
                if (tag.printedUnitPrice != null && t.unitPrices.isNotEmpty()) assertTrue("$photo $tag", TagTruth.rightUnitPrice(tag, t))
            }
        }
    }

    @Test fun `a till receipt gives no tags`() {
        assertEquals(0, scores.single { it.photo == "tag_uk63756_0" }.tags)
    }

    @Test fun `most readable tags are found`() {
        assertEquals("19 of 21", "${british.sumOf { it.found }} of ${british.sumOf { it.counted }}")
        assertEquals("55 of 71", (scores - british.toSet()).let { all -> "${all.sumOf { it.found }} of ${all.sumOf { it.counted }}" })
    }

    @Test fun `most names are at least half right`() {
        assertEquals("49 of 63", "${scores.sumOf { it.namesRight }} of ${scores.sumOf { it.names }}")
    }

    /** Update a line only after checking the photo's tags against truth.json. */
    @Test fun `each photo reads as before`() {
        val now = scores.joinToString("\n") { s ->
            "${s.photo.padEnd(14)} found ${s.found} of ${s.counted}; ${s.tags} tags, ${s.good} certain; " +
                "sizes ${s.sizesRight} of ${s.sizes}; unit prices ${s.unitPricesRight} of ${s.unitPrices}"
        }
        assertEquals(EXPECTED.trimIndent(), now)
    }

    private companion object {
        const val EXPECTED = """
        tag_120489_0   found 2 of 3; 2 tags, 1 certain; sizes 0 of 0; unit prices 0 of 0
        tag_120492_0   found 3 of 3; 3 tags, 3 certain; sizes 3 of 3; unit prices 2 of 2
        tag_12376_0    found 1 of 1; 2 tags, 2 certain; sizes 1 of 1; unit prices 1 of 1
        tag_125749_0   found 2 of 5; 3 tags, 2 certain; sizes 2 of 3; unit prices 2 of 2
        tag_12710_0    found 4 of 4; 4 tags, 1 certain; sizes 1 of 1; unit prices 1 of 1
        tag_128053_0   found 4 of 4; 4 tags, 4 certain; sizes 1 of 1; unit prices 2 of 2
        tag_150553_0   found 0 of 4; 0 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_150553_1   found 0 of 4; 0 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_152539_0   found 7 of 7; 7 tags, 7 certain; sizes 3 of 3; unit prices 0 of 0
        tag_2084_0     found 0 of 2; 0 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_47978_0    found 3 of 3; 3 tags, 3 certain; sizes 3 of 3; unit prices 3 of 3
        tag_47978_1    found 1 of 2; 2 tags, 2 certain; sizes 2 of 2; unit prices 2 of 2
        tag_51044_0    found 4 of 4; 4 tags, 4 certain; sizes 2 of 2; unit prices 4 of 4
        tag_51044_1    found 4 of 4; 4 tags, 4 certain; sizes 1 of 1; unit prices 4 of 4
        tag_52523_0    found 5 of 6; 5 tags, 5 certain; sizes 0 of 0; unit prices 0 of 0
        tag_52523_1    found 5 of 5; 5 tags, 5 certain; sizes 0 of 0; unit prices 0 of 0
        tag_65793_0    found 7 of 7; 7 tags, 5 certain; sizes 3 of 4; unit prices 2 of 2
        tag_65794_0    found 8 of 8; 11 tags, 10 certain; sizes 2 of 2; unit prices 3 of 3
        tag_uk12344_0  found 2 of 2; 2 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk12344_1  found 2 of 2; 2 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk12376_0  found 2 of 2; 2 tags, 2 certain; sizes 1 of 1; unit prices 1 of 1
        tag_uk12376_1  found 1 of 1; 2 tags, 1 certain; sizes 0 of 0; unit prices 2 of 2
        tag_uk12379_0  found 0 of 1; 0 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk12708_0  found 1 of 1; 1 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk12710_0  found 3 of 3; 3 tags, 1 certain; sizes 1 of 1; unit prices 1 of 1
        tag_uk12710_1  found 1 of 1; 2 tags, 1 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk12712_0  found 0 of 1; 0 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk12715_0  found 0 of 0; 0 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk63756_0  found 0 of 0; 0 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk7502_0   found 1 of 1; 1 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        tag_uk7502_1   found 1 of 1; 1 tags, 0 certain; sizes 0 of 0; unit prices 0 of 0
        """
    }
}
