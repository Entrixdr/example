package app.aisle.walk

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import app.aisle.AisleApp
import app.aisle.MainActivity
import app.aisle.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the app going while steps are tracked, and says so. What it does and for how long is up to [WalkController]. */
class WalkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tracking: Job? = null
    private val controller: WalkController get() = (application as AisleApp).container.walk

    override fun onBind(intent: Intent?): IBinder? = null

    /** The intent is null when Android starts the service again after closing the app for its memory. */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            controller.stop()
            tracking?.cancel()
            finish()
            return START_NOT_STICKY
        }
        if (tracking?.isActive == true) return START_STICKY
        if (!comeToFront()) {
            stopSelf()
            return START_NOT_STICKY
        }
        tracking = scope.launch {
            controller.track()
            finish()
        }
        return START_STICKY
    }

    override fun onDestroy() = scope.cancel()

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** False when Android does not allow it: without the permission, or when restarting it with the app out of sight. */
    private fun comeToFront(): Boolean {
        if (!controller.isAllowed) return false
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
    }

    private fun notification(): Notification {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName("Step tracking").build(),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, intent(this).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_walk)
            .setColor(GREEN)
            .setContentTitle("Tracking your steps for the map")
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            // Android would otherwise wait ten seconds before showing it.
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    internal companion object {
        const val STOP = "app.aisle.walk.STOP"
        const val NOTIFICATION = 1
        private const val CHANNEL = "walk"
        private const val GREEN = 0xFF12472F.toInt()

        fun intent(context: Context) = Intent(context, WalkService::class.java)
    }
}
