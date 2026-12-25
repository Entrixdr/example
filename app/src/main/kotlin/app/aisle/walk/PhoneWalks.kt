package app.aisle.walk

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.aisle.data.SettingsRepository
import app.aisle.data.ShoppingRepository
import app.aisle.data.StoreMapRepository

/** Watches for the first shelf scan or tick of a trip while the app is in front, and has the steps tracked from there. */
@Composable
internal fun TrackSteps(controller: WalkController) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(controller, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { controller.startWhenShopping() }
    }
}

/** Android asks for this from version 10 on. Before, counting steps needed no permission. */
internal fun canCountSteps(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

internal fun phoneWalkController(
    context: Context,
    shopping: ShoppingRepository,
    storeMap: StoreMapRepository,
    settings: SettingsRepository,
    clock: () -> Long,
) = WalkController(
    shopping, storeMap, settings,
    sensors = PhoneStepSensors(context, clock),
    stoppedTrip = RememberedStop(context),
    hasPermission = { canCountSteps(context) },
    startService = {
        // The app may have gone out of sight a moment ago. Then the next scan or tick starts it.
        try {
            context.startService(WalkService.intent(context))
        } catch (_: IllegalStateException) {
        }
    },
    clock = clock,
)

private class RememberedStop(context: Context) : StoppedTrip {
    private val saved = context.getSharedPreferences("walk", Context.MODE_PRIVATE)

    override var id: Long?
        get() = saved.getLong(TRIP, NONE).takeIf { it != NONE }
        set(value) = saved.edit { putLong(TRIP, value ?: NONE) }

    private companion object {
        const val TRIP = "stoppedTrip"
        const val NONE = -1L
    }
}
