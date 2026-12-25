package app.aisle.ui.receipt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.keepScreenOn
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.camera.CameraGate
import app.aisle.camera.CameraView
import app.aisle.camera.rememberCameraState
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.shelf.CameraControls
import app.aisle.ui.shelf.photoOrNull
import app.aisle.ui.shelf.rememberTextReader
import kotlinx.coroutines.launch

@Composable
fun ReceiptScreen(container: AppContainer, nav: AisleNav) {
    val model = viewModel { ReceiptViewModel(container.shopping, createSavedStateHandle()) }
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.isFinished) { if (state.isFinished) nav.toList() }

    val goBack = { if (!model.back()) nav.back() }
    BackHandler(state.canStepBack) { goBack() }
    val check = state.check
    when {
        check != null -> ReceiptReport(state, check, model, goBack)
        !state.isAiming -> ReceiptParts(state, model, goBack)
        else -> CameraGate("Check the receipt against your trolley", withoutCamera = "Go back" to goBack) { ReceiptCamera(state, model, goBack) }
    }
}

@Composable
private fun ReceiptCamera(state: ReceiptState, model: ReceiptViewModel, goBack: () -> Unit) {
    val camera = rememberCameraState()
    val reader = rememberTextReader()
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(model) {
        model.onShown()
        onStopOrDispose { }
    }
    LaunchedEffect(state.photo) { state.photo?.let { photo -> model.readPhoto { reader.read(photo.asAndroidBitmap()) } } }
    ReceiptAim(
        state = state,
        camera = CameraControls(
            torchIsOn = camera.torchIsOn,
            setTorch = camera::setTorch.takeIf { camera.hasTorch },
            takePhoto = {
                model.takingPhoto()
                scope.launch {
                    val photo = camera.photoOrNull()
                    if (photo == null) model.photoNotTaken() else model.photoTaken(photo.asImageBitmap())
                }
            },
            hasFailed = camera.hasFailed,
        ),
        onBack = goBack,
    ) { CameraView(camera, Modifier.fillMaxSize().keepScreenOn()) }
}
