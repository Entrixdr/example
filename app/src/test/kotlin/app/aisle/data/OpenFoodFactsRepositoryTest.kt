package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.diet.ProductFacts
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OpenFoodFactsRepositoryTest {
    private val server = MockWebServer()
    private val http = OpenFoodFactsClient.httpClient()
    private lateinit var db: AisleDatabase
    private lateinit var repo: ProductRepository
    private var now = 1_800_000_000_000L
    private var locale = Locale.US

    @Before
    fun setUp() {
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java)
            .build()
        repo = repository(http)
    }

    private fun repository(http: OkHttpClient): ProductRepository {
        val client = OpenFoodFactsClient(http, server.url("/"), "Aisle/1.2.3 (Android)", { now }, { locale })
        return OpenFoodFactsRepository(db.products(), client) { now }
    }

    @After
    fun tearDown() {
        server.close()
        db.close()
    }

    private fun reply(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun dropConnection() =
        server.enqueue(MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build())

    private fun product(code: String, extra: String = "\"product_name\":\"Thing\"") =
        """{"code":"$code","product":{"code":"$code",$extra},"status":1,"status_verbose":"product found"}"""

    private fun found(r: ProductResult) = r as ProductResult.Found
    private suspend fun read(json: String): ProductFacts {
        reply(product(NUTELLA, json))
        return found(repo.lookup(NUTELLA)).facts
    }

    private fun facts(code: String?, vararg categories: String) =
        ProductFacts(barcode = code, name = "Thing", categoryTags = categories.toList())

    private fun search(vararg codes: String, category: String = "en:hazelnut-spreads") = reply(
        """{"count":${codes.size},"page":1,"page_size":40,"products":[${
            codes.joinToString { """{"code":"$it","product_name":"P$it","categories_tags":["en:spreads","$category"]}""" }
        }]}""",
    )

    private fun candidates(r: SwapResult) = (r as SwapResult.Candidates).products.map { it.barcode }

    // Lookup

    @Test
    fun `a real product is read completely`() = runBlocking {
        reply(NUTELLA_JSON)
        assertEquals(
            ProductResult.Found(
                ProductFacts(
                    barcode = NUTELLA,
                    name = "Nutella",
                    brand = "Ferrero, Nutella",
                    quantityText = "400 g e",
                    ingredientsText = "sugar, palm oil, HAZELNUTS (13%), skimmed MILK powder (8.7%), " +
                        "low-fat cocoa (7.4%), emulsifiers: lecithins (SOYA), vanillin.",
                    ingredientsLanguage = "en",
                    allergenTags = setOf("en:milk", "en:nuts", "en:soybeans"),
                    tracesTags = emptySet(),
                    analysisTags = setOf("en:palm-oil", "en:non-vegan", "en:vegetarian"),
                    labelTags = setOf("en:vegetarian", "en:no-gluten", "fr:triman"),
                    categoryTags = listOf(
                        "en:breakfasts", "en:spreads", "fr:pates-a-tartiner", "en:hazelnut-spreads",
                    ),
                ),
                fetchedAtMillis = now,
                fromCache = false,
            ),
            repo.lookup(NUTELLA),
        )
    }

    @Test
    fun `the request names the app, asks only for the fields it uses and says nothing about the user`() = runBlocking {
        reply(product(NUTELLA))
        repo.lookup(NUTELLA)
        val sent = server.takeRequest()
        assertEquals("GET", sent.method)
        assertEquals("/api/v2/product/$NUTELLA.json", sent.url.encodedPath)
        assertEquals("Aisle/1.2.3 (Android)", sent.headers["User-Agent"])
        assertEquals(setOf("fields"), sent.url.queryParameterNames)
        assertEquals(setOf("Host", "User-Agent", "Accept-Encoding", "Connection"), sent.headers.names())
        assertTrue("ingredients_text_en" in sent.url.queryParameter("fields")!!.split(","))
    }

    @Test
    fun `a compressed barcode is looked up in full`() = runBlocking {
        reply(product("0049000006346"))
        assertEquals("049000006346", found(repo.lookup("04963406")).facts.barcode)
        assertEquals("/api/v2/product/049000006346.json", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `an invalid barcode is not found without calling the server`() = runBlocking {
        assertEquals(ProductResult.NotFound, repo.lookup("3017620422004"))
        assertEquals(ProductResult.NotFound, repo.lookup("https://example.com"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a missing product is not found whatever the status code and is asked for again`() = runBlocking {
        val missing = """{"code":"$NUTELLA","status":0,"status_verbose":"product not found"}"""
        reply(missing)
        reply(missing, 404)
        reply("""{"code":"$NUTELLA","status":"1","product":{}}""")
        reply("""{"code":"$NUTELLA","product":null,"status":0}""")
        repeat(4) { assertEquals(ProductResult.NotFound, repo.lookup(NUTELLA)) }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `null, missing, empty and mistyped fields are survived`() = runBlocking {
        val f = read(
            """"product_name":null,"product_name_en":"  ","generic_name":7,"brands":["Acme","Foods"],"quantity":400,
            "ingredients_text":"","ingredients_lc":null,"lang":5,"allergens_tags":null,"traces_tags":"en:milk, en:eggs",
            "ingredients_analysis_tags":{},"labels_tags":[null,"",3,"en:organic"],"surprise":{"a":[1]}""",
        )
        assertEquals("Acme, Foods", f.brand)
        assertEquals("400", f.quantityText)
        assertNull(f.ingredientsText)
        assertNull("no ingredients, so no language for them", f.ingredientsLanguage)
        assertEquals(emptySet<String>(), f.allergenTags)
        assertEquals(setOf("en:milk", "en:eggs"), f.tracesTags)
        assertEquals(emptySet<String>(), f.analysisTags)
        assertEquals(setOf("3", "en:organic"), f.labelTags)
        assertEquals(emptyList<String>(), f.categoryTags)
        assertEquals("the brand stands in for a missing name", "Acme, Foods", f.name)
    }

    @Test
    fun `English ingredients are preferred`() = runBlocking {
        val f = read(""""ingredients_text":"Zucker, Milch","ingredients_text_en":"sugar, milk","ingredients_lc":"de"""")
        assertEquals("sugar, milk" to "en", f.ingredientsText to f.ingredientsLanguage)
    }

    @Test
    fun `other ingredients keep their own language`() = runBlocking {
        val f = read(""""ingredients_text":"Zucker","ingredients_text_en":"","ingredients_lc":"de","lang":"fr"""")
        assertEquals("Zucker" to "de", f.ingredientsText to f.ingredientsLanguage)
    }

    @Test
    fun `the product language stands in when the ingredients have none`() = runBlocking {
        assertEquals("fr", read(""""ingredients_text":"sucre","lang":"fr"""").ingredientsLanguage)
    }

    @Test
    fun `an unknown language is not guessed`() = runBlocking {
        assertNull(read(""""ingredients_text":"sucre","ingredients_lc":"xx","lang":"french"""").ingredientsLanguage)
    }

    @Test
    fun `allergen marks around words do not hide the words`() = runBlocking {
        val f = read(""""ingredients_text_en":"skim _milk_ powder, _SOYA_lecithin, whole_egg_powder, _nuts_"""")
        assertEquals("skim milk powder, SOYA lecithin, whole egg powder, nuts", f.ingredientsText)
    }

    // Failures

    @Test
    fun `a busy server and a broken one are told apart`() = runBlocking {
        reply("slow down", 429)
        reply("<html>oops</html>", 503)
        reply("<html>hotel wifi</html>", 200)
        reply("<html>gone</html>", 404)
        reply("""{"code":"$NUTELLA","product":{"product_""")
        assertEquals(
            listOf(FailReason.BUSY, FailReason.SERVER, FailReason.SERVER, FailReason.SERVER, FailReason.SERVER)
                .map { ProductResult.Failed(it) },
            List(5) { repo.lookup(NUTELLA) },
        )
        assertEquals("only connection problems are retried", 5, server.requestCount)
    }

    @Test
    fun `a dropped connection is retried once`() = runBlocking {
        dropConnection()
        reply(product(NUTELLA))
        assertEquals("Thing", found(repo.lookup(NUTELLA)).facts.name)
    }

    @Test
    fun `a connection that keeps dropping is offline after one retry`() = runBlocking {
        repeat(6) { dropConnection() }
        assertEquals(ProductResult.Failed(FailReason.OFFLINE), repo.lookup(NUTELLA))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `no network is offline`() = runBlocking {
        server.close()
        assertEquals(ProductResult.Failed(FailReason.OFFLINE), repo.lookup(NUTELLA))
        assertEquals(SwapResult.Failed(FailReason.OFFLINE), repo.swapCandidates(facts(NUTELLA, "en:spreads")))
    }

    @Test
    fun `a server that never answers is offline`() = runBlocking {
        repeat(2) { server.enqueue(MockResponse.Builder().onResponseStart(SocketEffect.Stall).build()) }
        val impatient = repository(http.newBuilder().readTimeout(200, TimeUnit.MILLISECONDS).build())
        assertEquals(ProductResult.Failed(FailReason.OFFLINE), impatient.lookup(NUTELLA))
    }

    @Test
    fun `calls are given ten seconds`() {
        assertEquals(
            listOf(10_000, 10_000, 10_000, 10_000),
            listOf(http.connectTimeoutMillis, http.readTimeoutMillis, http.writeTimeoutMillis, http.callTimeoutMillis),
        )
    }

    @Test
    fun `cancelling a lookup cancels the call`() = runBlocking {
        server.enqueue(MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).body(product(NUTELLA)).build())
        val lookup = async(Dispatchers.Default) { repo.lookup(NUTELLA) }
        withContext(Dispatchers.IO) { server.takeRequest() }
        val call = http.dispatcher.runningCalls().single()
        lookup.cancelAndJoin()
        assertTrue(call.isCanceled())
        assertTrue(lookup.isCancelled)
    }

    // Throttle

    @Test
    fun `the sixteenth lookup in a minute is refused without calling`() = runBlocking {
        repeat(16) { reply("""{"status":0}""") }
        repeat(15) { assertEquals(ProductResult.NotFound, repo.lookup(NUTELLA)) }
        assertEquals(ProductResult.Failed(FailReason.BUSY), repo.lookup(NUTELLA))
        assertEquals(15, server.requestCount)
        now += 59_999
        assertEquals(ProductResult.Failed(FailReason.BUSY), repo.lookup(NUTELLA))
        now += 1
        assertEquals(ProductResult.NotFound, repo.lookup(NUTELLA))
    }

    @Test
    fun `the eleventh search in a minute is refused, separately from lookups`() = runBlocking {
        repeat(10) { reply("""{"products":[]}""") }
        repeat(10) { assertEquals(SwapResult.Candidates(emptyList()), repo.swapCandidates(facts(null, "en:spreads"))) }
        assertEquals(SwapResult.Failed(FailReason.BUSY), repo.swapCandidates(facts(null, "en:spreads")))
        reply(product(NUTELLA))
        assertEquals("Thing", found(repo.lookup(NUTELLA)).facts.name)
        assertEquals(11, server.requestCount)
    }

    @Test
    fun `setting the clock back does not lock lookups out`() = runBlocking {
        repeat(16) { reply("""{"status":0}""") }
        repeat(15) { repo.lookup(NUTELLA) }
        now -= 3_600_000
        assertEquals(ProductResult.NotFound, repo.lookup(NUTELLA))
    }

    // Cache

    @Test
    fun `a product under thirty days old comes from the cache`() = runBlocking {
        reply(NUTELLA_JSON)
        val first = found(repo.lookup(NUTELLA))
        now += THIRTY_DAYS - 1
        assertEquals(first.copy(fromCache = true), repo.lookup(NUTELLA))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `the same product is found in the cache whichever way it was scanned`() = runBlocking {
        reply(product("0049000006346"))
        repo.lookup("0049000006346")
        assertTrue(found(repo.lookup("04963406")).fromCache)
        assertTrue(found(repo.lookup("049000006346")).fromCache)
    }

    @Test
    fun `an older product is refreshed`() = runBlocking {
        reply(product(NUTELLA))
        repo.lookup(NUTELLA)
        now += THIRTY_DAYS
        reply(product(NUTELLA, "\"product_name\":\"New recipe\""))
        val refreshed = found(repo.lookup(NUTELLA))
        assertEquals("New recipe", refreshed.facts.name)
        assertEquals(now, refreshed.fetchedAtMillis)
        assertFalse(refreshed.fromCache)
    }

    @Test
    fun `a product dated in the future is refreshed`() = runBlocking {
        reply(product(NUTELLA))
        repo.lookup(NUTELLA)
        now -= THIRTY_DAYS
        reply(product(NUTELLA))
        assertFalse(found(repo.lookup(NUTELLA)).fromCache)
    }

    @Test
    fun `an older product is used as it is when it cannot be refreshed`() = runBlocking {
        reply(product(NUTELLA))
        val first = found(repo.lookup(NUTELLA))
        now += THIRTY_DAYS
        reply("", 503)
        assertEquals(first.copy(fromCache = true), repo.lookup(NUTELLA))
        server.close()
        assertEquals(first.copy(fromCache = true), repo.lookup(NUTELLA))
    }

    @Test
    fun `a product removed from the database is no longer served from the cache`() = runBlocking {
        reply(product(NUTELLA))
        repo.lookup(NUTELLA)
        now += THIRTY_DAYS
        reply("""{"status":0}""", 404)
        assertEquals(ProductResult.NotFound, repo.lookup(NUTELLA))
        server.close()
        assertEquals(ProductResult.Failed(FailReason.OFFLINE), repo.lookup(NUTELLA))
    }

    // Swaps

    @Test
    fun `swaps are searched by category and country, most scanned first, with nothing about the diet`() = runBlocking {
        search("3017620425035", "0009800895007")
        assertEquals(
            listOf("3017620425035", "0009800895007"),
            candidates(repo.swapCandidates(facts(NUTELLA, "en:spreads", "en:hazelnut-spreads"))),
        )
        val url = server.takeRequest().url
        assertEquals("/api/v2/search", url.encodedPath)
        assertEquals(
            setOf("categories_tags", "countries_tags", "fields", "page_size", "sort_by"),
            url.queryParameterNames,
        )
        assertEquals("en:hazelnut-spreads", url.queryParameter("categories_tags"))
        assertEquals("en:united-states", url.queryParameter("countries_tags"))
        assertEquals("40", url.queryParameter("page_size"))
        assertEquals("unique_scans_n", url.queryParameter("sort_by"))
    }

    @Test
    fun `the country follows the phone and is left out when unknown`() = runBlocking {
        val expected = mapOf(
            Locale.UK to "en:united-kingdom",
            Locale.forLanguageTag("tr-TR") to "en:turkey",
            Locale.forLanguageTag("cs-CZ") to "en:czech-republic",
            Locale.forLanguageTag("fr-CI") to "en:cote-d-ivoire",
            Locale.forLanguageTag("bs-BA") to "en:bosnia-and-herzegovina",
            Locale.forLanguageTag("es-419") to null,
            Locale.forLanguageTag("en-ZZ") to null,
            Locale.ENGLISH to null,
        )
        for ((l, tag) in expected) {
            locale = l
            search()
            repo.swapCandidates(facts(NUTELLA, "en:spreads"))
            assertEquals(l.toString(), tag, server.takeRequest().url.queryParameter("countries_tags"))
        }
    }

    @Test
    fun `the most specific category that describes the food is used`() = runBlocking {
        val cases = mapOf(
            listOf("en:spreads", "en:chocolate-spreads", "fr:pates-a-tartiner") to "en:chocolate-spreads",
            listOf("en:salts", "en:table-salts", "en:Groceries") to "en:table-salts",
            listOf("en:waters", "en:natural-mineral-waters", "en:eaux-min\u00e9rales") to "en:natural-mineral-waters",
            listOf("en:snacks", "en:biscuits", "en:Snack dolci") to "en:biscuits",
            listOf("en:beverages", "en:sodas", "en:plant-based-foods") to "en:sodas",
            listOf("fr:pates-a-tartiner") to "fr:pates-a-tartiner",
        )
        for ((tags, chosen) in cases) {
            search()
            repo.swapCandidates(facts(NUTELLA, *tags.toTypedArray()))
            assertEquals(chosen, server.takeRequest().url.queryParameter("categories_tags"))
        }
    }

    @Test
    fun `a product without a useful category has no swaps and makes no call`() = runBlocking {
        assertEquals(SwapResult.Candidates(emptyList()), repo.swapCandidates(facts(NUTELLA)))
        assertEquals(
            SwapResult.Candidates(emptyList()),
            repo.swapCandidates(facts(NUTELLA, "en:plant-based-foods-and-beverages", "en:Food")),
        )
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the product itself, repeats and nameless products are not swaps`() = runBlocking {
        reply(
            """{"products":[{"code":"0049000006346","product_name":"Self"},{"code":"$NUTELLA","product_name":"A"},
            {"code":"$NUTELLA","product_name":"A again"},{"code":"3017620425035","product_name":""},
            {"product_name":"No code"},null,"junk",{"code":3017620429484,"product_name":"Number code"}]}""",
        )
        assertEquals(
            listOf(NUTELLA, "3017620429484"),
            candidates(repo.swapCandidates(facts("049000006346", "en:spreads"))),
        )
    }

    @Test
    fun `found swaps can be looked up without signal`() = runBlocking {
        search("3017620425035")
        repo.swapCandidates(facts(NUTELLA, "en:hazelnut-spreads"))
        server.close()
        assertTrue(found(repo.lookup("3017620425035")).fromCache)
    }

    @Test
    fun `without signal, cached products of the same category are offered`() = runBlocking {
        search(NUTELLA, "3017620425035")
        repo.swapCandidates(facts(null, "en:hazelnut-spreads"))
        search("96385074", category = "en:jams")
        repo.swapCandidates(facts(null, "en:jams"))
        server.close()
        assertEquals(
            listOf("3017620425035"),
            candidates(repo.swapCandidates(facts(NUTELLA, "en:spreads", "en:hazelnut-spreads"))),
        )
        assertEquals(SwapResult.Failed(FailReason.OFFLINE), repo.swapCandidates(facts(NUTELLA, "en:honeys")))
    }

    @Test
    fun `an unreadable search result is a server failure`() = runBlocking {
        reply("<html></html>")
        reply("""{"error":"x"}""")
        repeat(2) { assertEquals(SwapResult.Failed(FailReason.SERVER), repo.swapCandidates(facts(null, "en:jams"))) }
    }

    private companion object {
        const val NUTELLA = "3017620422003"
        const val THIRTY_DAYS = 30L * 24 * 60 * 60 * 1000
        const val NUTELLA_JSON = """{"code":"3017620422003","product":{"allergens_tags":["en:milk","en:nuts",
            "en:soybeans"],"brands":"Ferrero, Nutella","categories_tags":["en:breakfasts","en:spreads",
            "fr:pates-a-tartiner","en:hazelnut-spreads"],"code":"3017620422003","ingredients_analysis_tags":
            ["en:palm-oil","en:non-vegan","en:vegetarian"],"ingredients_lc":"en","ingredients_text":
            "sugar, palm oil, HAZELNUTS (13%), skimmed MILK powder (8.7%), low-fat cocoa (7.4%), emulsifiers: lecithins (SOYA), vanillin.",
            "ingredients_text_en":
            "sugar, palm oil, HAZELNUTS (13%), skimmed MILK powder (8.7%), low-fat cocoa (7.4%), emulsifiers: lecithins (SOYA), vanillin.",
            "labels_tags":["en:vegetarian","en:no-gluten","fr:triman"],"lang":"en","product_name":"Nutella",
            "product_name_en":"Nutella","quantity":"400 g e","traces_tags":[]},"status":1,
            "status_verbose":"product found"}"""
    }
}
