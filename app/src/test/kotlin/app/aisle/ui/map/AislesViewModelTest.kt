package app.aisle.ui.map

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.aisle.data.AisleRepository
import app.aisle.data.RoomAisleRepository
import app.aisle.data.RoomShoppingRepository
import app.aisle.data.db.AisleDatabase
import app.aisle.ui.shelf.refusingWhenFull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class AislesViewModelTest {
    private lateinit var db: AisleDatabase
    private lateinit var shopping: RoomShoppingRepository
    private lateinit var model: AislesViewModel
    private val watching = CoroutineScope(Dispatchers.Default)
    private var isFull = false

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AisleDatabase::class.java).build()
        shopping = RoomShoppingRepository(db) { 0 }
        runBlocking { shopping.addStore("Corner Shop") }
        model = AislesViewModel(shopping, refusingWhenFull<AisleRepository>(RoomAisleRepository(db)) { isFull })
        watching.launch { model.state.collect {} }
    }

    @After
    fun tearDown() {
        runBlocking { for (scope in listOf(model.viewModelScope, watching)) scope.coroutineContext.job.cancelAndJoin() }
        db.close()
        Dispatchers.resetMain()
    }

    private fun await(what: (AislesState) -> Boolean): AislesState = runBlocking {
        try {
            withTimeout(10_000) { model.state.first { it != null && what(it) }!! }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("never happened, last was ${model.state.value}", e)
        }
    }

    private fun await(vararg names: String) = await { state -> state.aisles.map { it.name } == names.toList() }

    @Test
    fun `aisles are added at the end, and once only`() {
        await()
        for (name in listOf("Aisle 1", " ", "Aisle 2", "aisle 1", "Freezers")) model.add(name)
        await("Aisle 1", "Aisle 2", "Freezers")
    }

    @Test
    fun `quick taps each move it on by one, and never past the end`() {
        for (name in listOf("A", "B", "C", "D")) model.add(name)
        val a = await("A", "B", "C", "D").aisles.first().id
        repeat(2) { model.move(a, 1) }
        await("B", "C", "A", "D")
        repeat(5) { model.move(a, 1) }
        await("B", "C", "D", "A")
        repeat(9) { model.move(a, -1) }
        await("A", "B", "C", "D")
    }

    @Test
    fun `a new name is taken unless another aisle has it`() {
        for (name in listOf("Aisle 1", "Aisle 2")) model.add(name)
        val first = await("Aisle 1", "Aisle 2").aisles.first().id
        model.startRenaming(first)
        await { it.renaming == Renaming(first) }
        model.rename("aisle 2")
        assertEquals(listOf("Aisle 1", "Aisle 2"), await { it.renaming?.isTaken == true }.aisles.map { it.name })
        model.rename(" ")
        model.rename("Aisle 1 left")
        await { it.renaming == null }
        await("Aisle 1 left", "Aisle 2")
    }

    @Test
    fun `a removed aisle is gone, and a full phone is said`() {
        for (name in listOf("Aisle 1", "Aisle 2")) model.add(name)
        val first = await("Aisle 1", "Aisle 2").aisles.first().id
        model.remove(first)
        await("Aisle 2")
        isFull = true
        model.add("Aisle 3")
        await { it.isNotSaved }
        model.notSavedSeen()
        await { !it.isNotSaved }
        await("Aisle 2")
    }
}
