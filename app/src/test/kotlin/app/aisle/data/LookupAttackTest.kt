package app.aisle.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.core.diet.ProductFacts
import app.aisle.data.builtin.BuiltInProducts
import app.aisle.data.builtin.packProducts
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** Lookups against a server that notes when each request reaches it, and with a product list that is damaged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LookupAttackTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = AtomicLong(1_800_000_000_000L)
    private val arrivals: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    private var answer: (RecordedRequest) -> MockResponse = { missing() }
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                arrivals += now.get()
                return answer(request)
            }
        }
    }
    private lateinit var db: AisleDatabase

    @Before
    fun setUp() {
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        server.close()
        db.close()
    }

    private fun missing() = MockResponse.Builder().code(404).body("""{"status":0}""").build()

    private fun product(code: String) =
        MockResponse.Builder().body("""{"code":"$code","product":{"code":"$code","product_name":"Thing"},"status":1}""").build()

    private val empty by lazy { BuiltInProducts(folder.newFolder(), 1) { packProducts(folder.newFolder(), emptyList()).inputStream() } }

    private fun repository(
        builtIn: BuiltInProducts = empty,
        http: OkHttpClient = OpenFoodFactsClient.httpClient(),
        address: HttpUrl = server.url("/"),
    ) = OpenFoodFactsRepository(db.products(), OpenFoodFactsClient(http, address, "Aisle/1.2.3 (Android)", now::get), builtIn, now::get)

    private fun assertNeverMoreThanFifteenAMinute() {
        val times = arrivals.sorted()
        val closest = times.zip(times.drop(15)) { first, sixteenth -> sixteenth - first }.minOrNull() ?: 60_000
        assertTrue("16 requests reached the server within $closest ms", closest >= 60_000)
    }

    // The limit

    @Test
    fun `requests that take a while to leave keep to fifteen in any minute`() = runBlocking {
        val slowStart = object : Dns {
            override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).also { now.addAndGet(8_000) }
        }
        val repo = repository(http = OpenFoodFactsClient.httpClient().newBuilder().dns(slowStart).build())
        // One that waits for the network, and then the rest over the same connection.
        repeat(15) { repo.lookup(CODE) }
        now.addAndGet(52_000)
        repeat(15) { repo.lookup(CODE) }
        assertNeverMoreThanFifteenAMinute()
    }

    @Test
    fun `requests that are sent on or sent again count as well`() = runBlocking {
        val repo = repository()
        answer = { request ->
            if (request.url.encodedPath.startsWith("/api")) {
                MockResponse.Builder().code(302).addHeader("Location", server.url("/moved")).build()
            } else {
                missing()
            }
        }
        repeat(20) { repo.lookup(CODE) }
        assertNeverMoreThanFifteenAMinute()
    }

    @Test
    fun `however lookups go, never more than fifteen reach the server in any minute`() = runBlocking {
        repeat(8) { round ->
            arrivals.clear()
            now.addAndGet(3_600_000)
            val random = Random(round)
            answer = {
                now.addAndGet(random.nextLong(0, 3_000))
                when (random.nextInt(7)) {
                    0 -> MockResponse.Builder().code(503).addHeader("Retry-After", "0").build()
                    1 -> MockResponse.Builder().code(408).build()
                    2 -> MockResponse.Builder().code(302).addHeader("Location", server.url("/moved")).build()
                    3 -> MockResponse.Builder().onRequestStart(SocketEffect.CloseSocket()).build()
                    4 -> MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
                    else -> missing()
                }
            }
            val repo = repository()
            repeat(40) {
                now.addAndGet(random.nextLong(0, 9_000))
                List(random.nextInt(1, 4)) { async { repo.lookup(CODE) } }.awaitAll()
            }
            assertTrue("${arrivals.size} arrived", arrivals.size > 15)
            assertNeverMoreThanFifteenAMinute()
        }
    }

    @Test
    fun `a network that lets nothing through does not use up the lookups`() = runBlocking {
        // The way a shop's Wi-Fi answers before its log-in page: something is there, but not with the right papers.
        val hasty = OpenFoodFactsClient.httpClient().newBuilder().callTimeout(200, TimeUnit.MILLISECONDS).build()
        val repo = repository(http = hasty, address = server.url("/").newBuilder().scheme("https").build())
        repeat(16) { assertEquals("try $it", ProductResult.Failed(FailReason.OFFLINE), repo.lookup(CODE)) }
    }

    // A damaged product list

    private val shipped = (5_060_042_641_000L..5_060_042_643_999L).map { it.toString() }.filter { Barcode.readings(it).isNotEmpty() }
        .mapIndexed { n, code -> ProductFacts(code, "Crisps $n", categoryTags = listOf("en:crisps")) }

    private fun assertGoesOnline(builtIn: BuiltInProducts) = runBlocking {
        val repo = repository(builtIn)
        answer = { product(CODE) }
        repeat(3) { assertEquals("Thing", (repo.lookup(CODE) as ProductResult.Found).facts.name) }
        assertNull(repo.find("5000168198491"))
        assertEquals(emptyList<ProductFacts>(), repo.swapCandidates(ProductFacts(CODE, "Thing", categoryTags = listOf("en:crisps"))))
    }

    @Test
    fun `a product list that is cut off or no list at all leaves lookups to the network`() {
        val whole = packProducts(folder.newFolder(), shipped).readBytes()
        for (cut in listOf(0, 1, 5, whole.size / 2, whole.size - 1)) {
            assertGoesOnline(BuiltInProducts(folder.newFolder(), 1) { whole.copyOf(cut).inputStream() })
        }
        assertGoesOnline(BuiltInProducts(folder.newFolder(), 1) { "not a list".byteInputStream() })
    }

    @Test
    fun `an unpacked list that is damaged on the phone is unpacked again`() = runBlocking {
        val packed = packProducts(folder.newFolder(), shipped)
        val open: () -> InputStream = { packed.inputStream() }
        val damages = listOf<(File) -> Unit>(
            { it.writeBytes(ByteArray(0)) },
            { it.writeText("not a list".repeat(1_000)) },
            { file -> file.writeBytes(file.readBytes().let { it.copyOf(it.size / 2) }) },
            { file -> file.writeBytes(file.readBytes().apply { fill(0, fromIndex = 4_096) }) },
            { file -> file.writeBytes(file.readBytes().also { Random(1).nextBytes(it, 4_096, it.size) }) },
        )
        for ((n, damage) in damages.withIndex()) {
            val directory = folder.newFolder()
            BuiltInProducts(directory, 1, open = open).find("5060042641000")
            damage(File(directory, "products-1.db"))
            val repo = repository(BuiltInProducts(directory, 1, open = open))
            repeat(2) { for (product in shipped.take(5)) repo.lookup(product.barcode!!) }
            assertEquals("damage $n", shipped.take(5), shipped.take(5).map { repo.find(it.barcode!!) })
            assertNotNull(repo.swapCandidates(shipped.first()).firstOrNull())
        }
    }

    // Storage that fails

    @Test
    fun `a lookup goes on without the products kept on the phone when they cannot be read`() = runBlocking {
        val repo = repository()
        db.openHelper.writableDatabase.execSQL("DROP TABLE product_categories")
        db.openHelper.writableDatabase.execSQL("DROP TABLE products")
        answer = { product(CODE) }
        assertEquals("Thing", (repo.lookup(CODE) as ProductResult.Found).facts.name)
        assertNull(repo.find(CODE))
        assertEquals(emptyList<ProductFacts>(), repo.swapCandidates(ProductFacts(CODE, "Thing", categoryTags = listOf("en:crisps"))))
    }

    private companion object {
        const val CODE = "3017620422003"
    }
}
