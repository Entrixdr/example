package app.aisle.ui.shelf

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.aisle.data.ListItem
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.RoomStoreMapRepository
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

/** Real storage in memory, a clock that is set by hand, and one thread that stands in for the main thread. */
@OptIn(ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class)
class ViewModelRig : ExternalResource() {
    private val main = newSingleThreadContext("main")
    private val models = mutableListOf<ViewModel>()
    private lateinit var db: AisleDatabase
    lateinit var shopping: RoomShoppingRepository
    lateinit var map: RoomStoreMapRepository
    var now = 1_000_000L

    override fun before() {
        Dispatchers.setMain(main)
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Application>(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { now }
        map = RoomStoreMapRepository(db) { now }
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
