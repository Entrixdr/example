package app.aisle.ui.check

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aisle.camera.CameraGate
import app.aisle.ui.components.AisleIcons
import app.aisle.ui.components.AisleSheet
import app.aisle.ui.components.MainButton
import app.aisle.ui.components.SideButton
import app.aisle.ui.components.isLowWindow

/** Over a camera picture the colours cannot follow the theme: the picture is bright or dark whatever the phone is set to. */
private val Shade = Color(0x99000000)
private val OnShade = Color.White
private val TorchRoom = 88.dp

/** The part of the picture that should hold the barcode, or the ingredients. */
private class Guide(val width: Float, val height: Float)

private val BarcodeGuide = Guide(0.82f, 0.42f)
private val LabelGuide = Guide(0.9f, 0.98f)

@Composable
internal fun ScanView(view: CheckView.Scan, typed: TypedBarcode, camera: CheckCamera, notices: SnackbarHostState, actions: CheckActions) {
    val haptics = LocalHapticFeedback.current
    Docked(
        notices,
        dock = {
            val compare = "Compare ${view.checked}"
            when {
                view.checked < 2 -> SideButton("Type the barcode", actions.openTyping, Modifier.fillMaxWidth())
                isLargeText() && !isLowWindow() -> {
                    MainButton(compare, actions.openCompare, Modifier.fillMaxWidth())
                    SideButton("Type the barcode", actions.openTyping, Modifier.fillMaxWidth())
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SideButton("Type the barcode", actions.openTyping, Modifier.weight(1f))
                    MainButton(compare, actions.openCompare, Modifier.weight(1f))
                }
            }
        },
    ) {
        CameraGate("Point the camera at a barcode to check a product") {
            Picture(
                camera, BarcodeGuide,
                hint = if (camera.hasFailed) "The camera could not be opened. You can type the barcode." else "Hold the barcode in the frame",
                onBarcodes = if (view.isTyping) null else { barcodes -> if (actions.see(barcodes)) haptics.performHapticFeedback(Buzz) },
            )
        }
    }
    if (view.isTyping) TypeBarcode(typed, actions)
}

/** Android has no "confirm" before 11, and says nothing at all when asked for it. */
internal val Buzz = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress

@Composable
internal fun LabelView(view: CheckView.Label, camera: CheckCamera, notices: SnackbarHostState, actions: CheckActions) {
    var isCameraOn by remember { mutableStateOf(false) }
    Docked(
        notices,
        dock = {
            val text = when (view.problem) {
                null -> when {
                    view.productName != null -> "Ingredients of ${view.productName}"
                    camera.hasFailed -> null
                    else -> "Get the whole list in, from the word “Ingredients” on."
                }
                LabelProblem.NO_LIST -> "No ingredients list found. Get the word “Ingredients” in the frame, close enough to read."
                LabelProblem.NO_PICTURE -> "The camera could not take the picture. Try again."
            }
            text?.let {
                Text(
                    it,
                    Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (isCameraOn) {
                MainButton(
                    if (view.isReading) "Reading the label" else "Read the label",
                    { actions.readLabel(camera::readText) },
                    Modifier.fillMaxWidth(),
                    enabled = !view.isReading && !camera.hasFailed,
                )
            }
        },
    ) {
        CameraGate("Photograph the ingredients on a packet to check them") {
            DisposableEffect(Unit) {
                isCameraOn = true
                onDispose { isCameraOn = false }
            }
            Picture(
                camera, LabelGuide,
                hint = if (camera.hasFailed) "The camera could not be opened. Read the ingredients on the packet yourself." else "Fill the frame with the ingredients list",
            )
        }
        if (view.isReading) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).background(Shade, CircleShape).padding(16.dp).size(56.dp), color = OnShade)
        }
        CompositionLocalProvider(LocalContentColor provides OnShade) {
            BackButton(actions.back, Modifier.padding(4.dp).background(Shade, CircleShape))
        }
    }
}

@Composable
private fun Picture(camera: CheckCamera, guide: Guide, hint: String, onBarcodes: ((List<String>) -> Unit)? = null) {
    Box(Modifier.fillMaxSize()) {
        camera.View(Modifier.fillMaxSize(), onBarcodes)
        Column(Modifier.fillMaxSize()) {
            Text(
                hint,
                Modifier.fillMaxWidth().background(Shade).padding(horizontal = 64.dp, vertical = 16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleLarge,
                color = OnShade,
                textAlign = TextAlign.Center,
            )
            Frame(guide, Modifier.weight(1f).fillMaxWidth())
        }
        Torch(camera)
    }
}

@Composable
private fun BoxScope.Torch(camera: CheckCamera) {
    FilledIconToggleButton(
        camera.torchIsOn,
        camera::setTorch,
        Modifier.align(Alignment.BottomEnd).padding(16.dp).size(56.dp)
            .semantics { stateDescription = if (camera.torchIsOn) "on" else "off" },
        colors = IconButtonDefaults.filledIconToggleButtonColors(
            containerColor = Shade, contentColor = OnShade, checkedContainerColor = Color.White, checkedContentColor = Color.Black,
        ),
    ) {
        Icon(AisleIcons.Torch, contentDescription = "Torch")
    }
}

/** Darkens everything around the guide. In a low window the torch has its room beside the guide, not below it. */
@Composable
private fun Frame(guide: Guide, modifier: Modifier) {
    val isLow = isLowWindow()
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val torch = TorchRoom.toPx()
        val room = if (isLow) size.height else size.height - torch
        val hole = if (isLow) Size(size.width - 2 * torch, room * 0.9f) else Size(size.width * guide.width, room * guide.height)
        val from = Offset((size.width - hole.width) / 2, (room - hole.height) / 2)
        val corner = CornerRadius(16.dp.toPx())
        drawRect(Shade)
        drawRoundRect(Color.Black, from, hole, corner, blendMode = BlendMode.Clear)
        drawRoundRect(OnShade, from, hole, corner, style = Stroke(3.dp.toPx()))
    }
}

@Composable
private fun TypeBarcode(typed: TypedBarcode, actions: CheckActions) = AisleSheet("Type the barcode", actions.closeTyping) {
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    OutlinedTextField(
        typed.digits,
        actions.type,
        Modifier.fillMaxWidth().focusRequester(field),
        label = { Text("Barcode") },
        isError = typed.problem != null,
        supportingText = {
            Text(
                typed.problem ?: "The digits under the lines: 8, 12 or 13",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineMedium,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions { actions.lookUpTyped() },
    )
    MainButton("Check this product", actions.lookUpTyped, Modifier.fillMaxWidth(), enabled = typed.digits.isNotEmpty())
    SideButton("No barcode: photograph the ingredients", actions.photographLabel, Modifier.fillMaxWidth())
}
