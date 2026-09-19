package com.example.motolog.domain.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.VisibleForTesting
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.InputStream

/**
 * On-device receipt scanning: ML Kit text recognition (model delivered via Play
 * Services, inference itself runs offline) feeding [OfflineOcrEngine.parseVisionText].
 *
 * Returns null whenever recognition is unavailable (no Play Services, model not
 * downloaded yet) — the caller keeps the manual entry form untouched.
 */
class ReceiptScanner {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun scan(inputStream: InputStream): OcrScanResult? = withContext(Dispatchers.IO) {
        try {
            val bitmap = BitmapFactory.decodeStream(inputStream) ?: return@withContext null
            inputStream.close()
            val text = recognize(bitmap)
            bitmap.recycle()
            if (text.isNullOrBlank()) null else OfflineOcrEngine.parseVisionText(text)
        } catch (t: Throwable) {
            null
        }
    }

    /** Reuses an already-decoded bitmap (avoids a second full-res decode). */
    suspend fun scan(bitmap: Bitmap): OcrScanResult? = withContext(Dispatchers.IO) {
        try {
            val text = recognize(bitmap)
            if (text.isNullOrBlank()) null else OfflineOcrEngine.parseVisionText(text)
        } catch (t: Throwable) {
            null
        }
    }

    @VisibleForTesting
    internal suspend fun recognize(bitmap: Bitmap): String? = try {
        recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().text
    } catch (t: Throwable) {
        null
    }
}
