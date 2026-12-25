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
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class WalkControllerPropertiesTest {
    private class Phone(private val test: TestScope) {
        val clock = { 1_000_000 + test.testScheduler.currentTime }
        val shop = FakeShop(clock)
        val settings = FakeSettings(true)
        val sensors = FakeSensors()
        val stop = FakeStop()
        var isAllowed = true
        private var app: Job? = null
        private var service: Job? = null
        var controller = controller()
            private set

        val isInFront get() = app != null
        val isServing get() = service?.isActive == true

        private fun controller() = WalkController(
            shop.shopping, shop.storeMap, settings, sensors, stop, { isAllowed }, ::serve, clock, StandardTestDispatcher(test.testScheduler),
        )

        private fun serve() {
            if (!isServing) service = test.backgroundScope.launch { controller.track() }
        }

        fun toFront() {
            if (app == null) app = test.backgroundScope.launch { controller.startWhenShopping() }
        }

        fun toBack() {
            app?.cancel()
            app = null
        }

        /** Android closes the app, and starts the service again if it was running. */
        fun close() {
            val wasServing = isServing
            toBack()
            service?.cancel()
            pass(1)
            controller = controller()
            if (wasServing) serve()
        }

        fun pass(millis: Long) {
            test.advanceTimeBy(millis)
            test.runCurrent()
        }
    }

    /** What anyone would expect of a phone that has been through the same. */
    private class Expected(private val phone: Phone) {
        private val sure = ArrayList<Long>()
        private val checks = ArrayList<Long>()
        private var isOn = true
        private var shop = 1L
        var stopped: Long? = null

        /** When it ends by itself, or null when nothing is tracked. */
        var until: Long? = null

        private fun last(): Long? = (sure + checks.filter { check -> sure.any { abs(it - check) <= 30 * MINUTE } }).maxOrNull()

        fun noticed(isShelf: Boolean) {
            val before = last()
            (if (isShelf) sure else checks) += phone.clock()
            val now = last() ?: return
            if (now == before) return
            if (until != null || phone.isInFront && isOn && phone.isAllowed && stopped != phone.shop.tripsStarted) until = now + IDLE
        }

        fun stop() {
            if (until != null) stopped = phone.shop.tripsStarted
            until = null
        }

        fun finish() {
            sure.clear()
            checks.clear()
            until = null
        }

        fun switchOn(on: Boolean) {
            isOn = on
            if (!on) until = null
        }

        fun switchTo(store: Long) {
            if (store != shop) until = until?.let { maxOf(it, phone.clock() + IDLE) }
            shop = store
        }

        fun close() {
            val end = last()?.let { it + IDLE }
            until = end.takeIf { until != null && phone.isAllowed && it!! > phone.clock() }
        }
    }

    private fun TestScope.shopFor(random: Random) {
        val phone = Phone(this)
        val expected = Expected(phone)
        val did = ArrayList<String>()
        phone.toFront()
        phone.pass(1)
        repeat(120) {
            val what = EVENTS.random(random)
            did += what
            when (what) {
                "scan" -> { phone.shop.scan(); expected.noticed(isShelf = true) }
                "check" -> { phone.shop.check(); expected.noticed(isShelf = false) }
                "wait" -> phone.pass(listOf(1, 5, 20, 29, 31, 44, 46, 60, 600).random(random) * MINUTE)
                "stop" -> { phone.controller.stop(); expected.stop() }
                "finish" -> { phone.shop.finish(); expected.finish() }
                "switch shop" -> random.nextLong(1, 4).let { phone.shop.switchTo(Store(it, "Shop")); expected.switchTo(it) }
                "off" -> { phone.settings.state.value = phone.settings.state.value.copy(stepTracking = false); expected.switchOn(false) }
                "on" -> { phone.settings.state.value = phone.settings.state.value.copy(stepTracking = true); expected.switchOn(true) }
                "back" -> phone.toBack()
                "front" -> phone.toFront()
                "take away" -> { phone.isAllowed = false; phone.close(); expected.close() }
                "allow" -> phone.isAllowed = true
                "close" -> { phone.close(); expected.close() }
            }
            // Things take a few milliseconds, so nothing is told right when the time is up.
            phone.pass(if (expected.until?.let { abs(phone.clock() - it) < 20 } == true) 50 else 5)
            if (expected.until?.let { phone.clock() > it } == true) expected.until = null
            val isTracking = expected.until != null
            assertEquals(
                "after ${did.takeLast(20)}",
                listOf(isTracking, isTracking, if (isTracking) 1 else 0, expected.stopped),
                listOf(phone.controller.live.value != null, phone.isServing, phone.sensors.listeners, phone.controller.stopped.value),
            )
        }
    }

    @Test
    fun `whatever happens over the hours, it tracks when it should and only then`() {
        repeat(Integer.getInteger("phones", 200)) { seed -> runTest { shopFor(Random(seed)) } }
    }

    private companion object {
        const val MINUTE = 60_000L
        const val IDLE = 45 * MINUTE
        val EVENTS = listOf(
            "scan", "scan", "scan", "check", "check", "wait", "wait", "wait", "wait", "stop", "finish", "switch shop", "off", "on", "on", "back", "front", "front",
            "take away", "allow", "allow", "close",
        )
    }
}
