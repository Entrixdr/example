package app.aisle.camera

import android.graphics.Bitmap
import app.aisle.core.shelf.SeenBarcode
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/** Reads retail barcodes on the phone itself. */
class BarcodeReader : AutoCloseable {
    private val scanner: BarcodeScanner by lazy {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                .build(),
        )
    }

    /** The digits of every barcode in view, biggest first. */
    suspend fun read(image: InputImage): List<String> = scanner.process(image).await()
        .sortedByDescending { b -> b.boundingBox?.let { it.width() * it.height() } ?: 0 }
        .mapNotNull { it.rawValue }

    /** Every barcode in view. The boxes are those of the upright image, as [TextReader] gives them. */
    suspend fun locate(image: InputImage): List<SeenBarcode> = scanner.process(image).await().mapNotNull { b ->
        val digits = b.rawValue ?: return@mapNotNull null
        b.boundingBox?.let { SeenBarcode(digits, it.toBox()) }
    }

    suspend fun locate(photo: Bitmap): List<SeenBarcode> = locate(InputImage.fromBitmap(photo, 0))

    override fun close() = scanner.close()
}
