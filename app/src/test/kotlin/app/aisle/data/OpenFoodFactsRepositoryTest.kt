package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.diet.Allergen
import app.aisle.core.diet.Concern
import app.aisle.core.diet.DietChecker
import app.aisle.core.diet.DietProfile
import app.aisle.core.diet.Nutrition
import app.aisle.core.diet.ProductFacts
import app.aisle.core.diet.SwapRanker
import app.aisle.core.diet.Verdict
import app.aisle.data.builtin.BuiltInProducts
import app.aisle.data.builtin.packProducts
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.QueueDispatcher
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OpenFoodFactsRepositoryTest {
    private val server = MockWebServer().apply { dispatcher = QueueDispatcher().apply { setFailFast(true) } }
    private val http = OpenFoodFactsClient.httpClient()
    private lateinit var db: AisleDatabase
    private lateinit var repo: ProductRepository
    private val onPhone get() = repo as ProductsOnPhone
    private var shipped = emptyList<ProductFacts>()

    @get:Rule val folder = TemporaryFolder()
    private var now = 1_800_000_000_000L

    @Before
    fun setUp() {
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java)
            .build()
        repo = repository(http)
    }

    private fun repository(http: OkHttpClient): ProductRepository {
        val client = OpenFoodFactsClient(http, server.url("/"), "Aisle/1.2.3 (Android)") { now }
        return OpenFoodFactsRepository(db.products(), client, builtIn(shipped)) { now }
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

    /** Puts a product in the cache the only way there is: by looking it up. */
    private suspend fun cache(code: String, vararg categories: String, name: String = "P$code") {
        now += 60_000
        reply(product(code, """"product_name":"$name","categories_tags":[${categories.joinToString { "\"$it\"" }}]"""))
        found(repo.lookup(code))
        server.takeRequest()
    }

    private fun candidates(products: List<ProductFacts>) = products.map { it.barcode }
    private fun askedFor() = server.takeRequest(0, TimeUnit.SECONDS)?.url?.encodedPath?.substringAfterLast('/')

    private fun builtIn(products: List<ProductFacts>): BuiltInProducts {
        val packed = packProducts(folder.newFolder(), products)
        return BuiltInProducts(folder.newFolder(), 1) { packed.inputStream() }
    }

    private fun ship(vararg products: ProductFacts) {
        shipped = products.toList()
        repo = repository(http)
    }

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
        assertEquals("049000006346.json", askedFor())
        assertNull(askedFor())
    }

    @Test
    fun `a compressed barcode that is only listed as printed is found too`() = runBlocking {
        reply(MISSING)
        reply(product("03431209"))
        assertEquals("03431209", found(repo.lookup("03431209")).facts.barcode)
        assertEquals(listOf("034000003129.json", "03431209.json"), listOf(askedFor(), askedFor()))
        assertTrue(found(repo.lookup("03431209")).fromCache)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `eight digits that could be either kind are looked up as printed first`() = runBlocking {
        reply(product("00001977", "\"product_name\":\"Cracked Wheat Sourdough Bread\""))
        assertEquals("Cracked Wheat Sourdough Bread", found(repo.lookup("00001977")).facts.name)
        assertEquals("00001977.json", askedFor())
        assertNull(askedFor())
    }

    @Test
    fun `eight digits that could be either kind are looked up in full when not listed as printed`() = runBlocking {
        reply(MISSING, 404)
        reply(product("0021000009015"))
        assertEquals("021000009015", found(repo.lookup("02190105")).facts.barcode)
        assertEquals(listOf("02190105.json", "021000009015.json"), listOf(askedFor(), askedFor()))
        assertTrue(found(repo.lookup("02190105")).fromCache)
        assertTrue("the uncompressed barcode is the same product", found(repo.lookup("021000009015")).fromCache)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a product is only called missing when every reading of its barcode was checked`() = runBlocking {
        reply(MISSING)
        reply("", 503)
        assertEquals(ProductResult.Failed(FailReason.SERVER), repo.lookup("02190105"))
        reply(MISSING)
        reply(MISSING)
        assertEquals(ProductResult.NotFound, repo.lookup("02190105"))
    }

    @Test
    fun `the other reading is tried when an older product is no longer listed`() = runBlocking {
        reply(MISSING)
        reply(product("0021000009015"))
        repo.lookup("02190105")
        now += THIRTY_DAYS
        reply(MISSING)
        reply(product("02190105"))
        assertEquals("02190105", found(repo.lookup("02190105")).facts.barcode)
    }

    @Test
    fun `an older product found under its full barcode is refreshed there`() = runBlocking {
        reply(MISSING)
        reply(product("0021000009015"))
        val first = found(repo.lookup("02190105"))
        now += THIRTY_DAYS
        reply("", 503)
        assertEquals(first.copy(fromCache = true), repo.lookup("02190105"))
        assertEquals(
            listOf("02190105.json", "021000009015.json", "021000009015.json"),
            List(3) { askedFor() },
        )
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
    fun `no reply however broken makes a lookup crash`() = runBlocking {
        val oddValues = listOf(
            "null", "true", "0", "-1", "1e999", "123456789012345678901234567890", "\"\"", "\" \"", "\"null\"", "[]", "{}",
            "[null]", "[[]]", "[{}]", "[1,true,\"en:milk\",null]", "{\"0\":\"en:milk\"}", "\"\\ud800\"", "\"\\u0000\"",
        )
        val fields = OpenFoodFactsJson.FIELDS.split(",")
        for (field in fields) for (v in oddValues) {
            assertTrue(OpenFoodFactsJson.product(product(NUTELLA, "\"$field\":$v"), NUTELLA) is Fetched.Ok)
        }
        for (length in NUTELLA_JSON.indices) assertNull(OpenFoodFactsJson.product(NUTELLA_JSON.take(length), NUTELLA))
        val bodies = buildList {
            for (v in oddValues) {
                add(product(NUTELLA, fields.joinToString { "\"$it\":$v" }))
                add(v)
                add("""{"status":$v}""")
                add("""{"product":$v}""")
                add("""{"status":1,"product":$v}""")
                add("""{"status":$v,"product":{"product_name":"Thing"}}""")
            }
            add("[".repeat(100_000))
            add("{\"product\":".repeat(50_000))
            add("""{"status":1,"product":{"product_name":${"[".repeat(5_000)}${"]".repeat(5_000)}}}""")
            add(product(NUTELLA, "\"categories_tags\":[${List(5_000) { "\"en:c$it\"" }.joinToString()}]"))
            add("\ufeff" + product(NUTELLA))
            add("<!DOCTYPE html><html></html>")
        }
        for (body in bodies) {
            reply(body)
            now += THIRTY_DAYS
            val result = repo.lookup(NUTELLA)
            if (result is ProductResult.Found && !result.fromCache) {
                assertEquals(result.copy(fromCache = true), repo.lookup(NUTELLA))
                repo.swapCandidates(result.facts)
            }
        }
        assertEquals(bodies.size, server.requestCount)
    }

    @Test
    fun `a word such as null or unknown types are not taken for text`() = runBlocking {
        val f = read(""""product_name":true,"brands":{"a":1},"ingredients_text_en":["milk","soy"],"ingredients_text":7""")
        assertEquals("", f.brand.orEmpty())
        assertEquals("milk, soy", f.ingredientsText)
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
        val avoided = setOf(Allergen.MILK, Allergen.SOY, Allergen.EGGS, Allergen.TREE_NUTS)
        val findings = DietChecker.check(DietProfile(avoided), f).findings
        assertEquals(avoided.associateWith { Verdict.CONFLICT }, findings.associate { (it.concern as Concern.ForAllergen).allergen to it.verdict })
    }

    @Test
    fun `a marked allergen that cannot be read is not passed over`() = runBlocking {
        val f = read(""""ingredients_text_en":"Rice, _WEHAT_, water, salt"""")
        val finding = DietChecker.check(DietProfile(setOf(Allergen.GLUTEN)), f).findings.single()
        assertEquals(Verdict.UNKNOWN to "A marked allergen could not be read: WEHAT", finding.verdict to finding.evidence)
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
    }

    @Test
    fun `without a network lookups never run out, and they work as soon as there is one`() = runBlocking {
        val port = server.port
        server.close()
        repeat(20) { assertEquals("try $it", ProductResult.Failed(FailReason.OFFLINE), repo.lookup(NUTELLA)) }
        MockWebServer().use { back ->
            back.enqueue(MockResponse.Builder().body(product(NUTELLA)).build())
            back.start(port)
            assertEquals("Thing", found(repo.lookup(NUTELLA)).facts.name)
        }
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

    @Test
    fun `cancelling during a download cancels the call and saves nothing`() = runBlocking {
        server.enqueue(MockResponse.Builder().body(NUTELLA_JSON).throttleBody(16, 1, TimeUnit.SECONDS).build())
        val lookup = async(Dispatchers.Default) { repo.lookup(NUTELLA) }
        withContext(Dispatchers.IO) { server.takeRequest() }
        val call = http.dispatcher.runningCalls().single()
        delay(300)
        lookup.cancelAndJoin()
        assertTrue(call.isCanceled())
        assertNull(db.products().product(NUTELLA))
        assertEquals("a cancelled call is not tried again", 1, server.requestCount)
    }

    // Throttle

    @Test
    fun `retries count towards the fifteen calls a minute`() = runBlocking {
        repeat(40) { dropConnection() }
        repeat(8) { assertEquals(ProductResult.Failed(FailReason.OFFLINE), repo.lookup(NUTELLA)) }
        assertEquals(15, server.requestCount)
        assertEquals(ProductResult.Failed(FailReason.BUSY), repo.lookup(NUTELLA))
        assertEquals(15, server.requestCount)
    }

    @Test
    fun `cached products do not count towards the limit`() = runBlocking {
        reply(product(NUTELLA))
        repeat(40) { found(repo.lookup(NUTELLA)) }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `an older product is still shown when the limit is reached`() = runBlocking {
        reply(product(NUTELLA))
        repo.lookup(NUTELLA)
        now += THIRTY_DAYS
        repeat(15) { reply(MISSING) }
        repeat(15) { repo.lookup("3017620425035") }
        assertTrue(found(repo.lookup(NUTELLA)).fromCache)
    }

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
    fun `swaps come from the cache, most alike first, without calling the server`() = runBlocking {
        cache("3017620425035", "en:spreads", "en:sweet-spreads", "en:jams")
        cache("0009800895007", "en:spreads", "en:sweet-spreads", "en:hazelnut-spreads")
        cache("96385074", "en:beverages", "en:sodas")
        cache("3017620429484", "en:spreads")
        val calls = server.requestCount
        server.close()
        assertEquals(
            listOf("0009800895007", "3017620425035", "3017620429484"),
            candidates(repo.swapCandidates(facts(NUTELLA, "en:spreads", "en:sweet-spreads", "en:hazelnut-spreads"))),
        )
        assertEquals(calls, server.requestCount)
    }

    @Test
    fun `sharing only a category as wide as snacks or plant-based food does not make a swap`() = runBlocking {
        cache("3017620425035", "en:plant-based-foods-and-beverages", "en:snacks", "en:crisps", "en:Food")
        assertEquals(
            emptyList<ProductFacts>(),
            repo.swapCandidates(facts(NUTELLA, "en:plant-based-foods-and-beverages", "en:snacks", "en:biscuits", "en:Food")),
        )
        assertEquals(emptyList<ProductFacts>(), repo.swapCandidates(facts(NUTELLA)))
    }

    @Test
    fun `the product itself in any form and nameless products are not swaps`() = runBlocking {
        cache("0049000006346", "en:sodas")
        cache("3017620425035", "en:sodas", name = " ")
        cache("3017620429484", "en:sodas")
        for (code in listOf("049000006346", "0049000006346", "04963406")) {
            assertEquals(code, listOf("3017620429484"), candidates(repo.swapCandidates(facts(code, "en:sodas"))))
        }
        assertEquals(
            listOf("3017620429484", "0049000006346"),
            candidates(repo.swapCandidates(facts(null, "en:sodas"))),
        )
    }

    @Test
    fun `at most forty swaps are given`() = runBlocking {
        val first = 100_000_000_000L
        for (n in 0 until 45) {
            val body = (first + n).toString()
            val check = (10 - body.reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum() % 10) % 10
            cache("$body$check", "en:sodas")
        }
        assertEquals(40, candidates(repo.swapCandidates(facts(NUTELLA, "en:sodas"))).toSet().size)
    }

    /** Products of one kind, the most scanned first. */
    private fun crisps(count: Int) = (0 until count).map { n -> facts("${5_060_042_641_000L + n}", "en:crisps").copy(name = "Crisps $n") }

    @Test
    fun `when few of the most scanned products suit, the search goes further down the list`() = runBlocking {
        ship(*crisps(200).toTypedArray())
        val asked = mutableListOf<String>()
        val swaps = repo.swapCandidates(facts(NUTELLA, "en:crisps")) { asked += it.name; it.name in setOf("Crisps 90", "Crisps 150") }
        assertEquals(listOf("Crisps 90", "Crisps 150"), swaps.map { it.name })
        assertEquals("each is only looked at once", asked.distinct(), asked)
    }

    @Test
    fun `the search stops at the first forty when enough of them suit, and at three hundred when none does`() = runBlocking {
        ship(*crisps(400).toTypedArray())
        var looked = 0
        assertEquals(40, repo.swapCandidates(facts(NUTELLA, "en:crisps")) { looked++; true }.size)
        assertEquals(40, looked)
        looked = 0
        assertEquals(emptyList<ProductFacts>(), repo.swapCandidates(facts(NUTELLA, "en:crisps")) { looked++; false })
        assertEquals(300, looked)
    }

    @Test
    fun `a common loaf has a gluten free swap in the list that ships`() = runBlocking {
        val open = { ApplicationProvider.getApplicationContext<Application>().assets.open("products.bin") }
        val client = OpenFoodFactsClient(http, server.url("/"), "Aisle/1.2.3 (Android)") { now }
        val shipped = OpenFoodFactsRepository(db.products(), client, BuiltInProducts(folder.newFolder(), 1, open = open)) { now }
        val loaf = found(shipped.lookup("5010044000251")).facts
        val gluten = DietProfile(setOf(Allergen.GLUTEN))
        val swaps = shipped.swapCandidates(loaf) { DietChecker.check(gluten, it).overall == Verdict.NOTHING_FOUND }
        assertTrue(SwapRanker.rank(gluten, loaf, swaps).isNotEmpty())
    }

    // A full phone

    private val noRoom = { throw IOException("No space left on device") }

    @Test
    fun `without room for the built-in list a product is still looked up online, or says that room is missing`() = runBlocking {
        val client = OpenFoodFactsClient(http, server.url("/"), "Aisle/1.2.3 (Android)") { now }
        val full = OpenFoodFactsRepository(db.products(), client, BuiltInProducts(folder.newFolder(), 1, open = noRoom)) { now }
        cache("3017620425035", "en:spreads")
        assertNull(full.find(NUTELLA))
        assertEquals("the cache still has some", listOf("3017620425035"), candidates(full.swapCandidates(facts(NUTELLA, "en:spreads"))))
        reply(product(NUTELLA))
        assertEquals("Thing", found(full.lookup(NUTELLA)).facts.name)
        server.close()
        assertEquals(ProductResult.Failed(FailReason.NO_ROOM), full.lookup("96385074"))
    }

    @Test
    fun `a product that cannot be kept for later is still shown`() = runBlocking {
        db.openHelper.writableDatabase.query("PRAGMA max_page_count = 1").use { it.moveToFirst() }
        val long = "sugar, ".repeat(20_000) + "salt"
        assertEquals(long, read(""""product_name":"Thing","ingredients_text":"$long"""").ingredientsText)
        assertNull(onPhone.find(NUTELLA))
    }

    // Ratings

    private val rated = """"product_name":"Thing","nutriscore_grade":"d","nova_group":4,"additives_tags":["en:e129","en:e330"],
        "nutriments":{"sugars_100g":12.5,"salt_100g":"0.3","saturated-fat_100g":0,"fiber_100g":null,"proteins_100g":250}"""

    @Test
    fun `what the ratings need is read, and values that cannot be right are dropped`() = runBlocking {
        val p = read(rated)
        assertEquals('d', p.nutriScore)
        assertEquals(4, p.novaGroup)
        assertEquals(setOf("en:e129", "en:e330"), p.additiveTags)
        assertEquals(Nutrition(sugars = 12.5, salt = 0.3, saturatedFat = 0.0, fiber = null, protein = null), p.nutrition)
    }

    @Test
    fun `what the ratings need is still there when read back from the cache`() = runBlocking {
        val fetched = read(rated)
        val cached = found(repo.lookup(NUTELLA))
        assertTrue(cached.fromCache)
        assertEquals(fetched, cached.facts)
    }

    @Test
    fun `a grade or group outside its scale counts as unknown`() = runBlocking {
        val p = read(""""product_name":"Thing","nutriscore_grade":"not-applicable","nova_group":7""")
        assertNull(p.nutriScore)
        assertNull(p.novaGroup)
        assertEquals(Nutrition(), p.nutrition)
    }

    // Built-in products and numbers printed in the shop

    @Test
    fun `a built-in product is found without the network`() = runBlocking {
        val crisps = facts("5060042641000", "en:crisps").copy(nutriScore = 'c', novaGroup = 3)
        ship(crisps)
        val calls = server.requestCount
        assertEquals(ProductResult.Found(crisps, BuiltInProducts.AS_OF_MILLIS, fromCache = true), repo.lookup("5060042641000"))
        assertEquals(calls, server.requestCount)
    }

    @Test
    fun `a newer cached copy goes before the built-in one`() = runBlocking {
        cache(NUTELLA, "en:spreads", name = "Newer")
        ship(facts(NUTELLA, "en:spreads"))
        assertEquals("Newer", found(repo.lookup(NUTELLA)).facts.name)
    }

    @Test
    fun `swaps come from both the built-in and the cached products, each product once, the most alike first`() = runBlocking {
        cache("3017620425035", "en:spreads", name = "Cached")
        cache("3017620429484", "en:spreads", "en:nut-spreads", name = "In both")
        ship(
            facts("3017620429484", "en:spreads", "en:nut-spreads"),
            facts("5060042641000", "en:spreads"),
            facts(NUTELLA, "en:spreads", "en:nut-spreads"),
        )
        val swaps = repo.swapCandidates(facts(NUTELLA, "en:spreads", "en:nut-spreads"))
        assertEquals("3017620429484", swaps.first().barcode)
        assertEquals("In both", swaps.first().name)
        assertEquals(setOf("3017620429484", "3017620425035", "5060042641000"), swaps.map { it.barcode }.toSet())
        assertEquals(3, swaps.size)
    }

    @Test
    fun `an old cached copy of a built-in product is not offered as a swap, because its own page shows the built-in one`() = runBlocking {
        cache("3017620429484", "en:spreads", name = "Old copy")
        cache("3017620425035", "en:spreads", name = "Old and not built in")
        now += THIRTY_DAYS
        ship(facts("3017620429484", "en:spreads").copy(name = "Built in"))
        val swaps = repo.swapCandidates(facts(NUTELLA, "en:spreads"))
        assertEquals(setOf("Built in", "Old and not built in"), swaps.map { it.name }.toSet())
        assertEquals("Built in", found(repo.lookup("3017620429484")).facts.name)
    }

    @Test
    fun `a number printed in the shop is never looked up`() = runBlocking {
        val calls = server.requestCount
        for (code in listOf("2012345012349", "200000000004", "0200000000004", "400000000008", "0400000000008")) {
            assertEquals(code, ProductResult.PackedInShop, repo.lookup(code))
        }
        assertEquals(calls, server.requestCount)
    }

    @Test
    fun `an eight-digit own-brand number starting with 2 is a normal product`() = runBlocking {
        ship(facts("20724696", "en:almonds"))
        assertEquals("20724696", found(repo.lookup("20724696")).facts.barcode)
    }

    // What is on the phone

    @Test
    fun `a product is found on the phone without calling the server, however old it is`() = runBlocking {
        cache(NUTELLA)
        now += THIRTY_DAYS * 12
        ship(facts("5000168198491"))
        val calls = server.requestCount
        assertEquals("P$NUTELLA", onPhone.find(NUTELLA)?.name)
        assertEquals("5000168198491", onPhone.find("5000168198491")?.barcode)
        assertNull(onPhone.find("96385074"))
        assertEquals(calls, server.requestCount)
    }

    @Test
    fun `the built-in list is newer than an old product in the cache`() = runBlocking {
        cache(NUTELLA)
        ship(facts(NUTELLA))
        assertEquals("P$NUTELLA", onPhone.find(NUTELLA)?.name)
        now += THIRTY_DAYS
        assertEquals("Thing", onPhone.find(NUTELLA)?.name)
    }

    @Test
    fun `a product is found on the phone whichever way it was scanned`() = runBlocking {
        ship(facts("0049000006346"))
        for (code in listOf("04963406", "049000006346", "0049000006346")) assertEquals(code, "Thing", onPhone.find(code)?.name)
    }

    @Test
    fun `a wrong check digit or a number printed in the shop finds nothing on the phone`() = runBlocking {
        ship(facts(NUTELLA), facts("2012345012349"), facts("0200000000004"), facts("0400000000008"))
        for (code in listOf("3017620422004", "2012345012349", "0200000000004", "400000000008", "A107F3", "")) {
            assertNull(code, onPhone.find(code))
        }
    }

    private companion object {
        const val NUTELLA = "3017620422003"
        const val MISSING = """{"code":"","status":0,"status_verbose":"product not found"}"""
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
