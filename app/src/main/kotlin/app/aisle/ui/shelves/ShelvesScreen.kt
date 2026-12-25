package app.aisle.ui.shelves

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aisle.camera.CameraGate
import app.aisle.camera.CameraView
import app.aisle.camera.LiveFrame
import app.aisle.camera.rememberCameraState
import app.aisle.data.AppContainer
import app.aisle.ui.AisleNav
import app.aisle.ui.check.Buzz
import app.aisle.ui.shelf.BitmapText
import app.aisle.ui.shelf.CameraControls
import app.aisle.ui.shelf.CameraWindow
import app.aisle.ui.shelf.barcodesWith
import app.aisle.ui.shelf.photoOrNull
import app.aisle.ui.shelf.rememberBarcodeReader
import app.aisle.ui.shelf.rememberTextReader
import kotlinx.coroutines.launch

/** Walking along the shelves to put what stands there on the map. */
@Composable
fun ShelvesScreen(container: AppContainer, nav: AisleNav) {
    val model = viewModel {
        ShelvesViewModel(
            container.shopping, container.aisles, container.aisleNow, container.storeMap, container.products, container.productsOnPhone,
            createSavedStateHandle(),
        )
    }
    val state by model.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(model) { model.newFinds.collect { haptics.performHapticFeedback(Buzz) } }
    LifecycleStartEffect(model) {
        model.onShown()
        onStopOrDispose { model.onHidden() }
    }
    if (state.page == ShelvesPage.SHELVES && !state.isTypingOnly) {
        CameraGate("Add what is on the shelves", withoutCamera = "Type the products" to { model.typeOnly(true) }) {
            ShelvesCamera(state, model, nav)
        }
    } else {
        ShelvesContent(state, model, model.aisleActions, camera = null, onBack = nav::back) {}
    }
}

@Composable
private fun ShelvesCamera(state: ShelvesState, model: ShelvesViewModel, nav: AisleNav) {
    val camera = rememberCameraState()
    val reader = rememberTextReader()
    val barcodes = rememberBarcodeReader()
    val scope = rememberCoroutineScope()
    var view by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(state.photo) {
        state.photo?.asAndroidBitmap()?.let { photo -> model.readPhoto({ barcodes.locate(photo) }, BitmapText(photo, reader)) }
    }
    suspend fun read(live: LiveFrame) = model.onFrame(reader.read(live.image), CameraWindow(live.toView, view), live.barcodesWith(barcodes))

    ShelvesContent(
        state, model, model.aisleActions,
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
        onBack = nav::back,
    ) {
        CameraView(
            camera,
            Modifier.fillMaxSize().keepScreenOn().onSizeChanged { view = it },
            onFrame = if (state.isReading) ({ live -> read(live) }) else null,
        )
    }
}
