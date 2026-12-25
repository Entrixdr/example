package app.aisle.ui.aisles

import android.app.Application
import app.aisle.ui.shelf.ViewModelRig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AislePickerTest {
    @get:Rule val rig = ViewModelRig()

    private var notSaved = 0
    private val leaving = mutableListOf<Pair<Long?, Long?>>()
    private val job = Job()

    private fun withPicker(test: suspend AislePicker.() -> Unit) = rig.run {
        val scope = CoroutineScope(Dispatchers.Main + job)
        try {
            AislePicker(scope, rig.shopping, rig.aisles, rig.here, { notSaved++ }) { from, to -> leaving += from to to }.test()
        } finally {
            job.cancelAndJoin()
        }
    }

    private suspend fun AislePicker.until(what: String, isSo: (AisleChoice) -> Boolean): AisleChoice {
        rig.until(what) { isSo(state.value) }
        return state.value
    }

    /** Taps that follow each other sooner are taken for one. Then only what keeps the state is left of the picker's work. */
    private suspend fun aMoment() = rig.until("the end of the tap") { job.children.count() == 1 }

    @Test fun `without a shop there are no aisles to choose`() = withPicker {
        assertFalse(state.value.isKnown)
        val choice = until("the answer") { it.isKnown }
        assertFalse(choice.hasShop)
        goTo("Aisle 1")
        delay(50)
        assertNull(rig.here.aisle.first())
    }

    @Test fun `next aisle leads through the shop and makes those that are new`() = withPicker {
        rig.shopping.addStore("Corner Shop")
        until("the shop") { it.hasShop }
        for (name in listOf("Aisle 1", "Aisle 2", "Aisle 3")) {
            assertEquals(name, state.value.next)
            goTo(state.value.next)
            until(name) { it.aisle?.name == name }
            aMoment()
        }
        val all = state.value.aisles
        assertEquals(listOf("Aisle 1", "Aisle 2", "Aisle 3"), all.map { it.name })
        choose(all[0])
        assertEquals("Aisle 2", until("back at the first") { it.aisle == all[0] && it.next == "Aisle 2" }.next)
        assertEquals(listOf(null, all[0].id, all[1].id, all[2].id), leaving.map { it.first })
        assertEquals(listOf(all[0].id, all[1].id, all[2].id, all[0].id), leaving.map { it.second })
    }

    @Test fun `two quick taps on next go one aisle on`() = withPicker {
        rig.shopping.addStore("Corner Shop")
        goTo("Aisle 1")
        until("the first") { it.aisle?.name == "Aisle 1" && it.next == "Aisle 2" }
        aMoment()
        goTo(state.value.next)
        until("the second") { it.next == "Aisle 3" }
        goTo(state.value.next)
        delay(100)
        assertEquals("Aisle 2", state.value.aisle?.name)
    }

    @Test fun `a name the shop has already is that aisle`() = withPicker {
        val shop = rig.shopping.addStore("Corner Shop")
        val freezers = rig.aisles.addAisle(shop, "Freezers")
        until("the aisles") { it.aisles.size == 1 }
        open()
        until("the sheet") { it.isOpen }
        goTo("  freezers ")
        assertEquals(freezers, until("it") { it.aisle != null && !it.isOpen }.aisle?.id)
        assertEquals(1, state.value.aisles.size)
        aMoment()
        choose(state.value.aisle!!)
        aMoment()
        assertEquals("staying is not leaving", listOf<Pair<Long?, Long?>>(null to freezers), leaving)
        leaveOut()
        until("none") { it.aisle == null }
    }

    @Test fun `on a full phone the aisle stays as it was`() = withPicker {
        rig.shopping.addStore("Corner Shop")
        goTo("Aisle 1")
        until("it") { it.aisle?.name == "Aisle 1" }
        aMoment()
        rig.isFull = true
        goTo("Aisle 2")
        rig.until("the message") { notSaved == 1 }
        assertEquals("Aisle 1", state.value.aisle?.name)
    }
}
