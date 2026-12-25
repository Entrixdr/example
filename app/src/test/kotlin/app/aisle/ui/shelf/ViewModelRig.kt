package app.aisle.ui.shelf

import android.app.Application
import android.database.sqlite.SQLiteFullException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.aisles.AisleNow
import app.aisle.aisles.RememberedStay
import app.aisle.core.map.AisleDoubt
import app.aisle.core.map.AisleStay
import app.aisle.data.AisleRepository
import app.aisle.data.ListItem
import app.aisle.data.RoomAisleRepository
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository
import app.aisle.data.db.AisleDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.rules.ExternalResource
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation

/** Real storage in memory, a clock that is set by hand, and one thread that stands in for the main thread. */
@OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
class ViewModelRig : ExternalResource() {
    private val main = newSingleThreadContext("main")
    private val models = mutableListOf<ViewModel>()
    private lateinit var db: AisleDatabase
    lateinit var shopping: ShoppingRepository
    lateinit var map: StoreMapRepository
    lateinit var aisles: AisleRepository
    lateinit var here: AisleNow
    var now = 1_000_000L

    /** While it is, nothing can be stored. */
    var isFull = false

    /** How many more calls get through before the phone is full. */
    var room = Int.MAX_VALUE
    private val isFullNow get() = isFull || room-- <= 0

    override fun before() {
        Dispatchers.setMain(main)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), AisleDatabase::class.java).build()
        shopping = refusingWhenFull<ShoppingRepository>(RoomShoppingRepository(db) { now }) { isFullNow }
        map = refusingWhenFull<StoreMapRepository>(RoomStoreMapRepository(db) { now }) { isFullNow }
        aisles = refusingWhenFull<AisleRepository>(RoomAisleRepository(db)) { isFullNow }
        stay = object : RememberedStay {
            override var stay: AisleStay? = null
            override var doubt: AisleDoubt? = null
        }
        restart()
    }

    private lateinit var stay: RememberedStay

    /** As after Android closed the app. What is on the phone stays. */
    fun restart() {
        here = AisleNow(shopping, aisles, map, stay, { now })
    }

    /** Stopped before the main thread goes away, or its last coroutines would run into that. */
    fun <T : ViewModel> start(model: T): T = model.also { models += it }

    override fun after() {
        runBlocking { models.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        db.close()
        Dispatchers.resetMain()
        main.close()
    }

    fun run(test: suspend CoroutineScope.() -> Unit) = runBlocking(main) { test() }

    suspend fun items(): List<ListItem> = shopping.activeTrip.first()!!.items

    suspend fun until(what: String = "it", isTrue: suspend () -> Boolean) = try {
        withTimeout(5_000) { while (!isTrue()) delay(5) }
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
        throw AssertionError("$what did not happen", e)
    }
}

/** Fails as the real storage does on a phone without space left, except that what can be watched can still be read. */
internal inline fun <reified R : Any> refusingWhenFull(storage: R, crossinline isFull: () -> Boolean): R =
    Proxy.newProxyInstance(R::class.java.classLoader, arrayOf(R::class.java)) { _, method, args ->
        if (method.parameterTypes.lastOrNull() == Continuation::class.java && isFull()) throw SQLiteFullException("database or disk is full")
        try {
            method.invoke(storage, *args.orEmpty())
        } catch (e: InvocationTargetException) {
            throw e.targetException
        }
    } as R
