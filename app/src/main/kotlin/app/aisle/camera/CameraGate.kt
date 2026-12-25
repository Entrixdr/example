package app.aisle.camera

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton

/**
 * Shows [content] once the camera may be used; until then says what it is for. [withoutCamera] is what the user can do
 * instead, such as typing a barcode.
 */
@Composable
fun CameraGate(
    purpose: String,
    modifier: Modifier = Modifier,
    withoutCamera: Pair<String, () -> Unit>? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun isAllowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(isAllowed()) }
    var mustUseSettings by rememberSaveable { mutableStateOf(false) }
    // Android only says that it will not ask again. That is also so before the first answer, and closing the question is none.
    var couldAskAgain by rememberSaveable { mutableStateOf(false) }
    var wasUnclear by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        val isRefused = !granted && !activity.canAskAgain()
        mustUseSettings = isRefused && (couldAskAgain || wasUnclear)
        wasUnclear = isRefused
    }
    // The user may come back from the system settings with another answer.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = isAllowed() }
    if (allowed) return content()
    CameraNeeded(
        purpose = purpose,
        mustUseSettings = mustUseSettings,
        mayNeedSettings = wasUnclear,
        onAllow = {
            couldAskAgain = activity.canAskAgain()
            ask.launch(Manifest.permission.CAMERA)
        },
        onOpenSettings = {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (_: ActivityNotFoundException) {
                // Some phones have no such page. The text above the button says where to look.
            }
        },
        withoutCamera = withoutCamera,
        modifier = modifier,
    )
}

private fun Activity?.canAskAgain() = this?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) ?: false

@Composable
internal fun CameraNeeded(
    purpose: String,
    mustUseSettings: Boolean,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
    withoutCamera: Pair<String, () -> Unit>?,
    modifier: Modifier = Modifier,
    /** Nothing may have happened after "Allow camera", so there is another way beside it. */
    mayNeedSettings: Boolean = false,
) {
    Column(
        modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(purpose, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            if (mustUseSettings) {
                "The camera is turned off for Aisle. You can allow it under Permissions in the phone’s settings."
            } else {
                "Aisle needs the camera for this. Pictures are read on your phone, and never saved or sent."
            },
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (mustUseSettings) {
            MainButton("Open the phone’s settings", onOpenSettings, Modifier.fillMaxWidth())
        } else {
            MainButton("Allow camera", onAllow, Modifier.fillMaxWidth())
            if (mayNeedSettings) SideButton("Open the phone’s settings", onOpenSettings, Modifier.fillMaxWidth())
        }
        withoutCamera?.let { (label, action) -> SideButton(label, action, Modifier.fillMaxWidth()) }
    }
}
