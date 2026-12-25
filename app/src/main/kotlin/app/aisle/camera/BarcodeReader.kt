package app.aisle.camera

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

    override fun close() = scanner.close()
}
