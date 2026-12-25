package app.aisle.data

import app.aisle.core.diet.ProductFacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal sealed interface Fetched<out T> {
    data class Ok<T>(val value: T) : Fetched<T>
    data object Missing : Fetched<Nothing>
    data class Failed(val reason: FailReason) : Fetched<Nothing>
}

/** Talks to Open Food Facts. A request holds a barcode or a category and the phone's country, never the user's diet. */
internal class OpenFoodFactsClient(
    private val http: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val userAgent: String,
    clock: () -> Long,
    private val locale: () -> Locale,
) {
    private val lookups = Throttle(limit = 15, clock)
    private val searches = Throttle(limit = 10, clock)

    suspend fun product(code: String): Fetched<ProductFacts> {
        val url = baseUrl.newBuilder().addPathSegments("api/v2/product/$code.json")
            .addQueryParameter("fields", OpenFoodFactsJson.FIELDS).build()
        return fetch(lookups, url, readable = setOf(200, 404)) { body ->
            OpenFoodFactsJson.product(body, code)?.let { reply -> reply.facts?.let { Fetched.Ok(it) } ?: Fetched.Missing }
        }
    }

    suspend fun search(category: String): Fetched<List<ProductFacts>> {
        val url = baseUrl.newBuilder().addPathSegments("api/v2/search")
            .addQueryParameter("categories_tags", category)
            .apply { countryTag(locale())?.let { addQueryParameter("countries_tags", it) } }
            .addQueryParameter("fields", OpenFoodFactsJson.FIELDS)
            .addQueryParameter("page_size", "40")
            .addQueryParameter("sort_by", "unique_scans_n")
            .build()
        return fetch(searches, url, readable = setOf(200)) { body ->
            OpenFoodFactsJson.search(body)?.let { Fetched.Ok(it) }
        }
    }

    private suspend fun <T> fetch(
        throttle: Throttle,
        url: HttpUrl,
        readable: Set<Int>,
        read: (String) -> Fetched<T>?,
    ): Fetched<T> {
        if (!throttle.tryAcquire()) return Fetched.Failed(FailReason.BUSY)
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        val (code, body) = try {
            try {
                http.newCall(request).await()
            } catch (_: IOException) {
                http.newCall(request).await()
            }
        } catch (_: IOException) {
            return Fetched.Failed(FailReason.OFFLINE)
        }
        return when (code) {
            429 -> Fetched.Failed(FailReason.BUSY)
            in readable -> withContext(Dispatchers.Default) { read(body) } ?: Fetched.Failed(FailReason.SERVER)
            else -> Fetched.Failed(FailReason.SERVER)
        }
    }

    companion object {
        val BASE_URL = "https://world.openfoodfacts.org/".toHttpUrl()

        fun httpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}

/** Status code and body. The body is read before resuming, so cancelling also stops a download under way. */
private suspend fun Call.await(): Pair<Int, String> = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) {
                val reply = try {
                    response.use { it.code to it.body.string() }
                } catch (e: IOException) {
                    waiting.resumeWithException(e)
                    return
                }
                waiting.resume(reply)
            }

            override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)
        },
    )
}

/** Allows [limit] calls in any minute. */
internal class Throttle(private val limit: Int, private val clock: () -> Long) {
    private val calls = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(): Boolean {
        val now = clock()
        calls.removeAll { now - it !in 0 until 60_000 }
        if (calls.size >= limit) return false
        calls.addLast(now)
        return true
    }
}
