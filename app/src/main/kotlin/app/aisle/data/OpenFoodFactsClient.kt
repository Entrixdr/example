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
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal sealed interface Fetched {
    data class Ok(val facts: ProductFacts) : Fetched
    data object Missing : Fetched
    data class Failed(val reason: FailReason) : Fetched
}

/** Asks Open Food Facts for one product at a time. A request holds a barcode and nothing about the user. */
internal class OpenFoodFactsClient(
    private val http: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val userAgent: String,
    clock: () -> Long,
) {
    private val throttle = Throttle(limit = 15, clock)

    suspend fun product(code: String): Fetched {
        var permit = throttle.acquire() ?: return Fetched.Failed(FailReason.BUSY)
        val url = baseUrl.newBuilder().addPathSegments("api/v2/product/$code.json")
            .addQueryParameter("fields", OpenFoodFactsJson.FIELDS).build()
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        val (status, body) = try {
            http.newCall(request).await()
        } catch (first: IOException) {
            if (first.isNoConnection) {
                throttle.giveBack(permit)
                return Fetched.Failed(FailReason.OFFLINE)
            }
            permit = throttle.acquire() ?: return Fetched.Failed(FailReason.OFFLINE)
            try {
                http.newCall(request).await()
            } catch (second: IOException) {
                if (second.isNoConnection) throttle.giveBack(permit)
                return Fetched.Failed(FailReason.OFFLINE)
            }
        }
        return when (status) {
            200, 404 -> withContext(Dispatchers.Default) { OpenFoodFactsJson.product(body, code) }
                ?: Fetched.Failed(FailReason.SERVER)
            429 -> Fetched.Failed(FailReason.BUSY)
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

/** Without a connection nothing is asked, so it does not count towards the limit and trying again at once is no use. */
private val IOException.isNoConnection: Boolean
    get() = this is UnknownHostException || this is ConnectException || this is NoRouteToHostException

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

    /** A permit for one call, or null when there is none left. */
    @Synchronized
    fun acquire(): Long? {
        val now = clock()
        calls.removeAll { now - it !in 0 until 60_000 }
        if (calls.size >= limit) return null
        calls.addLast(now)
        return now
    }

    /** For a call that was not made after all. */
    @Synchronized
    fun giveBack(permit: Long) {
        calls.remove(permit)
    }
}
