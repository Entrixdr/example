package app.aisle.walk

import app.aisle.data.Store
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WalkControllerTest {
    private val minute = 60_000L

    /** The app and a phone that does what it is asked, with a service that can be killed. */
    private inner class Phone(private val test: TestScope, isOn: Boolean = true, stop: StoppedTrip = FakeStop()) {
        val clock = { 1_000_000 + test.testScheduler.currentTime }
        val shop = FakeShop(clock)
        val settings = FakeSettings(isOn)
        val sensors = FakeSensors()
        var isAllowed = true
        var timesStarted = 0
        private var app: Job? = null
        private var service: Job? = null

        val controller = WalkController(
            shop.shopping, shop.storeMap, settings, sensors, stop, { isAllowed },
            startService = {
                timesStarted++
                runService()
            },
            clock, StandardTestDispatcher(test.testScheduler),
        )

        val isTracking get() = controller.live.value != null

        fun runService() {
            if (service?.isActive != true) service = test.backgroundScope.launch { controller.track() }
        }

        fun toFront() {
            app = test.backgroundScope.launch { controller.startWhenShopping() }
            pass(1)
        }

        fun toBack() {
            app?.cancel()
            pass(1)
        }

        fun kill() {
            service?.cancel()
            pass(1)
        }

        fun pass(millis: Long) {
            test.advanceTimeBy(millis)
            test.runCurrent()
        }

        fun scan() {
            shop.scan()
            pass(1)
        }

        fun check() {
            shop.check()
            pass(1)
        }

        fun walk(steps: Int) = repeat(steps) {
            sensors.step(clock())
            pass(500)
        }

        fun assertAllQuiet() {
            assertNull(controller.live.value)
            assertEquals("sensors left on", 0, sensors.listeners)
            assertTrue("service left running", service?.isActive != true)
        }
    }

    private fun onPhone(isOn: Boolean = true, stop: StoppedTrip = FakeStop(), test: Phone.() -> Unit) = runTest { Phone(this, isOn, stop).test() }

    @Test
    fun `the first scan of a trip starts tracking, and nothing does before`() = onPhone {
        toFront()
        pass(10 * minute)
        assertAllQuiet()
        assertEquals(0, timesStarted)
        scan()
        assertTrue(isTracking)
        assertEquals(1, sensors.listeners)
        scan()
        assertEquals("already going", 1, timesStarted)
        assertEquals(1, shop.walksStarted)
    }

    @Test
    fun `nothing starts while tracking is switched off, and switching it on waits for the next scan`() = onPhone(isOn = false) {
        toFront()
        scan()
        assertAllQuiet()
        settings.state.value = settings.state.value.copy(stepTracking = true)
        pass(minute)
        assertAllQuiet()
        scan()
        assertTrue(isTracking)
    }

    @Test
    fun `nothing starts out of sight, and what was scanned before does not start it on the way back`() = onPhone {
        toFront()
        toBack()
        scan()
        pass(minute)
        toFront()
        assertAllQuiet()
        assertEquals(0, timesStarted)
        scan()
        assertTrue(isTracking)
        toBack()
        pass(minute)
        assertTrue("goes on in a pocket", isTracking)
    }

    @Test
    fun `without the permission or the sensors nothing starts`() = onPhone {
        isAllowed = false
        toFront()
        scan()
        assertEquals(0, timesStarted)
        runService()
        pass(1)
        assertAllQuiet()
        isAllowed = true
        sensors.arePresent = false
        scan()
        assertEquals(0, timesStarted)
        assertEquals(false, controller.isPossible)
        assertEquals(0, shop.walksStarted)
    }

    @Test
    fun `a phone that refuses the sensors ends it at once`() = onPhone {
        sensors.mayListen = false
        toFront()
        scan()
        assertEquals(1, timesStarted)
        assertAllQuiet()
    }

    @Test
    fun `finishing the trip ends it, and the next trip starts with its own first scan`() = onPhone {
        toFront()
        scan()
        walk(10)
        shop.finish()
        pass(1)
        assertAllQuiet()
        assertEquals(10, shop.savedPath(1).size)
        pass(minute)
        assertAllQuiet()
        assertEquals("the old trip's scans are not the new one's", 1, timesStarted)
        scan()
        assertTrue(isTracking)
        assertEquals(2, controller.live.value!!.walkId)
    }

    @Test
    fun `switching it off in the settings ends it`() = onPhone {
        toFront()
        scan()
        walk(3)
        settings.state.value = settings.state.value.copy(stepTracking = false)
        pass(1)
        assertAllQuiet()
        assertEquals(3, shop.savedPath(1).size)
    }

    @Test
    fun `losing the trip ends it`() = onPhone {
        toFront()
        scan()
        shop.leave()
        pass(1)
        assertAllQuiet()
    }

    @Test
    fun `correcting the shop halfway does not break the walk`() = onPhone {
        toFront()
        scan()
        shop.switchTo(Store(2, "Big Barn"))
        pass(minute)
        assertTrue(isTracking)
        repeat(4) {
            pass(30 * minute)
            scan()
            assertTrue("something was scanned in the new shop", isTracking)
        }
        assertEquals(1, shop.walksStarted)
        pass(46 * minute)
        assertAllQuiet()
    }

    @Test
    fun `when the walk is deleted with its shop, the next scan starts one for the shop the trip moved to`() = onPhone {
        toFront()
        scan()
        shop.isWalkGone = true
        shop.switchTo(Store(2, "Big Barn"))
        walk(25)
        assertAllQuiet()
        scan()
        assertTrue(isTracking)
        walk(25)
        assertEquals(listOf(2L), shop.steps.map { it.first }.distinct())
    }

    @Test
    fun `when the shop is deleted with its walk, tracking ends at once, so that a tick right after it starts again`() = onPhone {
        toFront()
        scan()
        pass(3_000)
        shop.isWalkGone = true
        shop.switchTo(Store(2, "Big Barn"))
        pass(1)
        assertAllQuiet()
        scan()
        assertTrue(isTracking)
        walk(25)
        assertEquals(20, shop.savedPath(2).size)
    }

    @Test
    fun `a full phone does not close the app, and what was walked meanwhile is written once there is room`() = onPhone {
        toFront()
        shop.isFull = true
        scan()
        assertAllQuiet()
        shop.isFull = false
        scan()
        assertTrue(isTracking)
        shop.isFull = true
        walk(25)
        assertTrue(isTracking)
        assertEquals(0, shop.steps.size)
        shop.isFull = false
        walk(20)
        assertEquals(40, shop.savedPath(1).size)
    }

    @Test
    fun `checking barcodes at home starts nothing, and near a shelf it counts`() = onPhone {
        toFront()
        repeat(3) { check() }
        pass(minute)
        assertEquals(0, timesStarted)
        runService()
        pass(1)
        assertAllQuiet()
        assertEquals(0, shop.walksStarted)
        pass(2 * 24 * 60 * minute)
        scan()
        assertTrue(isTracking)
        pass(20 * minute)
        check()
        pass(40 * minute)
        assertTrue("the packet was in the shop", isTracking)
        check()
        pass(6 * minute)
        assertAllQuiet()
    }

    @Test
    fun `it ends 45 minutes after the last scan or tick, and the next one starts a new walk`() = onPhone {
        toFront()
        scan()
        pass(44 * minute)
        assertTrue(isTracking)
        scan()
        pass(44 * minute)
        assertTrue("the second scan counts", isTracking)
        pass(2 * minute)
        assertAllQuiet()
        scan()
        assertTrue(isTracking)
        assertEquals(2, shop.walksStarted)
    }

    @Test
    fun `stop is for this trip only, and also holds after the app was closed`() {
        val stop = FakeStop()
        onPhone(stop = stop) {
            toFront()
            scan()
            controller.stop()
            pass(1)
            assertAllQuiet()
            assertEquals(1L, controller.stopped.value)
            scan()
            assertAllQuiet()
            assertTrue("the setting stays", settings.state.value.stepTracking)
        }
        onPhone(stop = stop) {
            toFront()
            scan()
            runService()
            pass(1)
            assertAllQuiet()
            shop.finish()
            pass(1)
            scan()
            assertTrue(isTracking)
        }
    }

    @Test
    fun `stop does nothing when nothing is tracked`() = onPhone {
        controller.stop()
        assertNull(controller.stopped.value)
    }

    @Test
    fun `when Android closes the app and starts the service again, a new walk begins`() = onPhone {
        toFront()
        scan()
        walk(4)
        toBack()
        kill()
        assertAllQuiet()
        pass(5 * minute)
        runService()
        pass(1)
        assertTrue(isTracking)
        assertEquals(2, controller.live.value!!.walkId)
        pass(39 * minute)
        assertTrue(isTracking)
        pass(2 * minute)
        assertAllQuiet()
    }

    @Test
    fun `when it is started again long after the last scan, there is no reason to track`() = onPhone {
        toFront()
        scan()
        kill()
        pass(50 * minute)
        runService()
        pass(1)
        assertAllQuiet()
        assertEquals(1, shop.walksStarted)
    }

    @Test
    fun `steps are written in batches and never twice unless they were corrected`() = onPhone {
        toFront()
        scan()
        walk(19)
        assertEquals("not before ten seconds are over", 0, shop.steps.size)
        walk(21)
        assertEquals(2, shop.steps.size)
        val written = shop.steps.flatMap { it.second }
        assertEquals(written.size, written.distinct().size)
        pass(minute)
        assertEquals("standing still writes nothing", 2, shop.steps.size)
        assertEquals(40, shop.savedPath(1).size)
    }

    @Test
    fun `the map can follow without reading anything back`() = onPhone {
        toFront()
        scan()
        assertEquals(emptyList<Any>(), assertNotNull(controller.live.value).let { controller.live.value!!.path })
        walk(5)
        val live = controller.live.value!!
        assertEquals(1L, live.tripId)
        assertTrue("${live.path.size}", live.path.size in 3..5)
        assertEquals(0, shop.steps.size)
    }
}
