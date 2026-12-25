package app.aisle.walk

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import app.aisle.core.walk.MotionEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow

internal class PhoneStepSensors(context: Context, private val clock: () -> Long) : StepSensors {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val steps = find(Sensor.TYPE_STEP_DETECTOR)
    private val turns = find(Sensor.TYPE_GAME_ROTATION_VECTOR)

    override val arePresent get() = steps != null && turns != null

    private fun find(type: Int): Sensor? = sensors?.run { getDefaultSensor(type, true) ?: getDefaultSensor(type) }

    @SuppressLint("WakelockTimeout")
    override fun events(): Flow<MotionEvent> = channelFlow {
        if (steps == null || turns == null) return@channelFlow
        // A sleeping phone drops the turns between two steps even when the steps themselves can wake it.
        val lock = if (steps.isWakeUpSensor && turns.isWakeUpSensor) null else power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aisle:steps")
        val thread = HandlerThread("steps")
        val listener = Listener { trySend(it) }
        try {
            lock?.acquire()
            thread.start()
            val handler = Handler(thread.looper)
            val isListening = sensors.registerListener(listener, steps, SensorManager.SENSOR_DELAY_FASTEST, 0, handler) &&
                sensors.registerListener(listener, turns, TURNS_MICROS, 0, handler)
            if (isListening) awaitClose()
        } finally {
            sensors.unregisterListener(listener)
            thread.quitSafely()
            lock?.release()
        }
    }.buffer(Channel.UNLIMITED)

    private inner class Listener(private val send: (MotionEvent) -> Unit) : SensorEventListener {
        private val stepClock = eventClock()
        private val turnClock = eventClock()

        private fun eventClock() = EventClock(clock, SystemClock::elapsedRealtimeNanos, System::nanoTime)

        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_STEP_DETECTOR -> send(MotionEvent.Stepped(stepClock.millisOf(event.timestamp)))
                Sensor.TYPE_GAME_ROTATION_VECTOR ->
                    send(MotionEvent.Turned(turnClock.millisOf(event.timestamp), orientationOf(event.values)))
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    private companion object {
        /** 50 times a second. */
        const val TURNS_MICROS = 20_000
    }
}
