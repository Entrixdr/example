package app.aisle.walk

import android.Manifest.permission.ACTIVITY_RECOGNITION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.ForegroundServiceStartNotAllowedException
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import app.aisle.AisleApp
import app.aisle.data.AppContainer
import app.aisle.data.SeenProduct
import app.aisle.ui.map.MapState
import app.aisle.ui.map.MapView
import app.aisle.ui.map.MapViewModel
import app.aisle.ui.map.Tracking
import app.aisle.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSensor
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(application = AisleApp::class, sdk = [33, 34, 35, 36])
class TrackingRulesTest {
    private val app: AisleApp = ApplicationProvider.getApplicationContext()
    private val container get() = app.container
    private val sensors = shadowOf(app.getSystemService(SensorManager::class.java))
    private var service: ServiceController<WalkService>? = null
    private var front: CoroutineScope? = null
    private var map: MapViewModel? = null
    private var settings: SettingsViewModel? = null
    private var starts = 0
    private val log = ArrayList<String>()

    // What should be so.
    private var isOn = false
    private var isAllowed = false
    private var isRunning = false
    private var stopped: Long? = null
    private var hasShelf = false

    private fun trip() = runBlocking { container.shopping.activeTrip.first()!!.id }

    private fun pump() {
        shadowOf(Looper.getMainLooper()).idle()
        while (true) deliver(shadowOf(app).nextStartedService ?: break)
        val now = service ?: return
        if (shadowOf(now.get()).isStoppedBySelf) {
            now.destroy()
            service = null
        }
    }

    private fun deliver(intent: Intent?, isKeptOut: Boolean = false) {
        val running = service ?: Robolectric.buildService(WalkService::class.java).create().also { service = it }
        if (isKeptOut) shadowOf(running.get()).setThrowInStartForeground(ForegroundServiceStartNotAllowedException("out of sight"))
        running.get().onStartCommand(intent, 0, ++starts)
    }

    private fun toFront() {
        if (front == null) front = CoroutineScope(Dispatchers.Main + Job()).also { it.launch { container.walk.startWhenShopping() } }
        map!!.lookAtPermission()
        settings!!.lookAtPermission()
        repeat(5) { pump(); Thread.sleep(4) }
    }

    private fun toBack() {
        front?.cancel()
        front = null
    }

    private fun openScreens() {
        map = MapViewModel(container.shopping, container.storeMap, container.settings, container.walk, SavedStateHandle()).also { m ->
            m.show(MapView.SHAPE)
            m.viewModelScope.launch { m.state.collect {} }
        }
        settings = SettingsViewModel(container.settings, container.shopping, container.storeMap, container.walk).also { s -> s.viewModelScope.launch { s.state.collect {} } }
    }

    /** Android closes the app. What was on the phone's storage is all that is left. */
    private fun die(): Boolean {
        val wasServing = service != null
        toBack()
        map!!.viewModelScope.cancel()
        settings!!.viewModelScope.cancel()
        service?.destroy()
        service = null
        until("the old app is gone") { container.walk.live.value == null }
        val walk = phoneWalkController(app, container.shopping, container.storeMap, container.settings, System::currentTimeMillis)
        AppContainer::class.java.getDeclaredField("walk\$delegate").apply { isAccessible = true }.set(container, lazyOf(walk))
        openScreens()
        return wasServing
    }

    private fun until(what: String, isSo: () -> Boolean) {
        val end = System.currentTimeMillis() + 30_000
        while (!isSo()) {
            pump()
            check(System.currentTimeMillis() < end) { "$what never happened after $log\nexpected on=$isOn allowed=$isAllowed running=$isRunning stopped=$stopped, saw ${seen()}" }
            Thread.sleep(3)
        }
    }

    private fun seen(): List<Any?> {
        val shape = (map!!.state.value as? MapState.Ready)?.shape
        val said = settings!!.state.value
        val isListening = sensors.listeners.isNotEmpty()
        // Asking Robolectric while the lock is being taken makes it forget the lock. It is taken before anything listens.
        val lock = (isListening || !isRunning) && ShadowPowerManager.getLatestWakeLock()?.isHeld == true
        val notice = service?.let { shadowOf(it.get()).lastForegroundNotification != null && !shadowOf(it.get()).isForegroundStopped } == true
        return listOf(shape?.tracking, said?.isTrackingSteps, said?.isWalking, isListening, lock, notice, container.walk.live.value != null)
    }

    private fun wanted(): List<Any?> {
        val tracking = when {
            !isOn || !isAllowed -> Tracking.OFF
            isRunning -> Tracking.RUNNING
            stopped == trip() -> Tracking.STOPPED
            else -> Tracking.WAITING
        }
        return listOf(tracking, isOn && isAllowed, isRunning, isRunning, isRunning, isRunning, isRunning)
    }

    private fun assertAgreed() {
        val wanted = wanted()
        until("agreement on $wanted") { seen() == wanted }
        repeat(8) { pump(); Thread.sleep(4) }
        assertEquals("$log", wanted, seen())
    }

    private fun noticed() {
        if (front != null && isOn && isAllowed && stopped != trip()) isRunning = true
    }

    private fun step(random: Random) {
        Thread.sleep(3)
        val what = listOf(
            "scan", "scan", "scan", "tick", "check", "answer yes", "answer yes", "answer no", "take away", "give back", "refuse notices", "allow notices", "stop notice", "stop map",
            "delete", "switch", "finish", "off", "back", "front", "front", "killed",
        ).random(random)
        log += what
        when (what) {
            "scan" -> {
                runBlocking { container.storeMap.sawOnShelf(listOf(SeenProduct(listOf("Custard", "Bananas", "Bleach").random(random), 200))) }
                hasShelf = true
                noticed()
            }
            "tick" -> {
                runBlocking { container.shopping.tick(container.shopping.addItem("Thing ${System.nanoTime()}"), null) }
                hasShelf = true
                noticed()
            }
            "check" -> {
                runBlocking { container.storeMap.scanned(SeenProduct("Packet ${System.nanoTime()}", null)) }
                if (hasShelf) noticed()
            }
            "answer yes", "answer no" -> {
                if (front == null) return
                if (what == "answer yes") { shadowOf(app).grantPermissions(ACTIVITY_RECOGNITION); isAllowed = true }
                if (random.nextBoolean()) shadowOf(app).grantPermissions(POST_NOTIFICATIONS)
                map!!.answered(canAskAgain = random.nextBoolean())
                settings!!.lookAtPermission()
                if (isAllowed) isOn = true
            }
            "take away" -> {
                shadowOf(app).denyPermissions(ACTIVITY_RECOGNITION)
                isAllowed = false
                isRunning = false
                if (die()) deliver(null)
            }
            "give back" -> {
                // In the phone's settings, so the app goes away and comes back.
                toBack()
                shadowOf(app).grantPermissions(ACTIVITY_RECOGNITION)
                isAllowed = true
                val wasRefused = map!!.let { m -> (m.state.value as? MapState.Ready)?.shape?.refusal != null }
                toFront()
                if (wasRefused) isOn = true
            }
            "refuse notices" -> shadowOf(app).denyPermissions(POST_NOTIFICATIONS)
            "allow notices" -> shadowOf(app).grantPermissions(POST_NOTIFICATIONS)
            "stop notice" -> {
                val notice = service?.let { shadowOf(it.get()).lastForegroundNotification } ?: return
                deliver(shadowOf(notice.actions.single().actionIntent).savedIntent)
                if (isRunning) stopped = trip()
                isRunning = false
            }
            "stop map" -> {
                map!!.stopTracking()
                if (isRunning) stopped = trip()
                isRunning = false
            }
            "delete" -> {
                settings!!.deleteSteps()
                if (isRunning) stopped = trip()
                isRunning = false
                until("deleted") { settings!!.state.value?.areStepsDeleted == true }
            }
            "switch" -> runBlocking {
                val shops = container.shopping.stores.first()
                container.shopping.switchStore((shops - container.shopping.activeTrip.first()!!.store).random(random).id)
            }
            "finish" -> {
                runBlocking { container.shopping.finishTrip(keepUnticked = true) }
                hasShelf = false
                isRunning = false
            }
            "off" -> {
                settings!!.stopTracking()
                isOn = false
                isRunning = false
            }
            "back" -> toBack()
            "front" -> toFront()
            "killed" -> {
                // Android may close it with the app out of sight, and then lets nothing come to the front.
                val isKeptOut = random.nextBoolean()
                if (die()) deliver(null, isKeptOut)
                if (isKeptOut) isRunning = false
            }
        }
    }

    @Test
    fun `whatever happens, the map, the settings, the notification and the sensors agree`() {
        for (type in listOf(Sensor.TYPE_STEP_DETECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR)) sensors.addSensor(ShadowSensor.newInstance(type))
        runBlocking {
            container.shopping.addStore("Corner Shop")
            container.shopping.addStore("Big Barn")
        }
        openScreens()
        toFront()
        assertAgreed()
        val random = Random(Build.VERSION.SDK_INT + 100 * Integer.getInteger("seed", 1))
        repeat(Integer.getInteger("steps", 40)) {
            step(random)
            assertAgreed()
            if (log.size > 30) log.removeAt(0)
        }
        toBack()
        service?.destroy()
        map!!.viewModelScope.cancel()
        settings!!.viewModelScope.cancel()
    }
}
