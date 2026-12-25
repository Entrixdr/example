package app.aisle.walk

import android.Manifest
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.aisle.AisleApp
import app.aisle.MainActivity
import app.aisle.data.SeenProduct
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSensor

@RunWith(RobolectricTestRunner::class)
@Config(application = AisleApp::class)
class WalkServiceTest {
    private val app: AisleApp = ApplicationProvider.getApplicationContext()
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val controller = Robolectric.buildService(WalkService::class.java)
    private val service: WalkService get() = controller.get()

    @Before
    fun setUp() = runBlocking {
        val sensors = shadowOf(app.getSystemService(SensorManager::class.java))
        for (type in listOf(Sensor.TYPE_STEP_DETECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR)) sensors.addSensor(ShadowSensor.newInstance(type))
        app.container.shopping.addStore("Corner Shop")
        app.container.settings.setStepTracking(true)
    }

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.ACTIVITY_RECOGNITION)

    private fun scan() = runBlocking { app.container.storeMap.sawOnShelf(listOf(SeenProduct("Custard", 200))) }

    private fun until(what: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!what()) {
            shadowOf(Looper.getMainLooper()).idle()
            check(System.currentTimeMillis() < end) { "never happened" }
            Thread.sleep(5)
        }
    }

    private val isTracking get() = app.container.walk.live.value != null

    private fun assertGone() {
        until { shadowOf(service).isStoppedBySelf }
        assertTrue(shadowOf(service).isForegroundStopped)
        until { !isTracking && !ShadowPowerManager.getLatestWakeLock().isHeld }
    }

    @Test
    @Config(sdk = [26, 29, 33, 34, 35, 36])
    fun `it runs in front with a quiet notification, and Stop ends this trip`() {
        allow()
        scan()
        assertEquals(Service.START_STICKY, service.onStartCommand(WalkService.intent(app), 0, 1))
        until { isTracking && ShadowPowerManager.getLatestWakeLock()?.isHeld == true }
        val shown = assertNotNull(shadowOf(service).lastForegroundNotification).let { shadowOf(service).lastForegroundNotification }
        assertEquals("Tracking your steps for the map", shadowOf(shown).contentTitle)
        assertEquals("Stop", shown.actions.single().title)
        assertEquals(NotificationManager.IMPORTANCE_LOW, notifications.getNotificationChannel(shown.channelId).importance)

        val stop = shadowOf(shown.actions.single().actionIntent).savedIntent
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(stop, 0, 2))
        assertGone()
        assertTrue("only this trip", runBlocking { app.container.settings.settings.first().stepTracking })
        assertNotNull(app.container.walk.stopped.value)
    }

    @Test
    @Config(sdk = [35])
    fun `finishing the trip ends the service`() {
        allow()
        scan()
        service.onStartCommand(WalkService.intent(app), 0, 1)
        until { isTracking }
        runBlocking { app.container.shopping.finishTrip(keepUnticked = true) }
        assertGone()
    }

    @Test
    @Config(sdk = [35])
    fun `without the permission it never goes to the front`() {
        scan()
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(WalkService.intent(app), 0, 1))
        assertNull(shadowOf(service).lastForegroundNotification)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertFalse(isTracking)
    }

    @Test
    @Config(sdk = [35])
    fun `started again by Android with nothing going on, it leaves at once`() {
        allow()
        service.onStartCommand(null, 0, 1)
        until { shadowOf(service).isStoppedBySelf }
        assertTrue(shadowOf(service).isForegroundStopped)
        assertFalse(isTracking)
    }

    @Test
    @Config(sdk = [35])
    fun `the manifest declares what the service needs`() {
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES)
        val asked = info.requestedPermissions!!.toSet()
        assertTrue(
            "$asked",
            asked.containsAll(
                listOf("ACTIVITY_RECOGNITION", "POST_NOTIFICATIONS", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_HEALTH", "WAKE_LOCK")
                    .map { "android.permission.$it" },
            ),
        )
        assertTrue("never where the user is", asked.none { "LOCATION" in it })
        val screen = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)
        assertEquals("the notification goes back to the open app", ActivityInfo.LAUNCH_SINGLE_TOP, screen.launchMode)
        val service = info.services!!.single { it.name == WalkService::class.java.name }
        assertFalse(service.exported)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH, service.foregroundServiceType)
        assertNotNull(app.packageManager.resolveService(Intent(app, WalkService::class.java), 0))
    }
}
