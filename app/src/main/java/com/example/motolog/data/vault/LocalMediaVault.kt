package com.example.motolog.data.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

class LocalMediaVault(private val context: Context) {
    private val receiptsDir: File
        get() = File(context.filesDir, "receipts").apply { if (!exists()) mkdirs() }

    private val manualsDir: File
        get() = File(context.filesDir, "manuals").apply { if (!exists()) mkdirs() }

    /**
     * Stores a compressed copy of a receipt bitmap in internal scoped storage,
     * completely isolated from the public Android Gallery / MediaStore.
     */
    fun saveCompressedReceipt(bitmap: Bitmap): String {
        val fileName = "receipt_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg"
        val destination = File(receiptsDir, fileName)
        FileOutputStream(destination).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
        }
        return destination.absolutePath
    }

    /**
     * Copies an external PDF file (e.g. workshop manual) into internal isolated storage.
     */
    fun saveOfflineManual(uri: Uri, vehicleId: Long): String? {
        return try {
            val destination = File(manualsDir, "manual_vehicle_${vehicleId}.pdf")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destination).use { output ->
                    input.copyTo(output)
                }
            }
            destination.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun getReceiptBitmap(path: String): Bitmap? {
        val file = File(path)
        return if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
    }

    /**
     * Best-effort removal of any vault file (receipts, manuals) by absolute path.
     */
    fun deleteFile(path: String?) {
        if (path == null) return
        val file = File(path)
        if (file.exists()) {
            file.delete()
        }
    }
}
