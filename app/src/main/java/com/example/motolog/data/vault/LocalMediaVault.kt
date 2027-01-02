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
     * Decodes a camera JPEG bounded to <= 1280 px on the long edge (a
     * full-resolution 12 MP shot is a ~46 MB transient and bloats the vault)
     * and applies the EXIF orientation so portraits are stored upright.
     * Returns an upright bitmap, or null if the stream cannot be decoded.
     */
    fun decodeBoundedUpright(inputStream: InputStream): Bitmap? {
        val rawBytes = inputStream.use { it.readBytes() }

        // Pass 1: bounds only (no pixel allocation)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)

        var sample = 1
        val longEdge = maxOf(bounds.outWidth, bounds.outHeight)
        while (longEdge / (sample * 2) >= 1280) sample *= 2

        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: return null

        // Pass 2: EXIF orientation (the camera writes rotation metadata)
        val orientation = try {
            val exif = androidx.exifinterface.media.ExifInterface(rawBytes.inputStream())
            when (exif.getAttributeInt(
                androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
            )) {
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: Exception) {
            0f
        }

        if (orientation == 0f) return decoded
        val matrix = android.graphics.Matrix().apply { postRotate(orientation) }
        val upright = Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height, matrix, true
        )
        if (upright != decoded) decoded.recycle()
        return upright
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

    /**
     * A free place for a file from a backup. Never the name of an existing file, so that the
     * current records keep theirs until the restore has succeeded.
     */
    fun newRestoredFile(name: String): File {
        val dir = if (name.startsWith("manual_")) manualsDir else receiptsDir
        return File(dir, "${name.substringBeforeLast('.').substringBefore("_restored")}_restored${UUID.randomUUID().toString().take(8)}.${name.substringAfterLast('.')}")
    }

    /** Bytes that restored files may take, leaving some for the phone itself. */
    val freeSpace: Long
        get() = (context.filesDir.usableSpace - MIN_FREE_SPACE).coerceAtLeast(0)

    /** Whether a path from a backup is a file of this vault. Anything else could be a file that must not be touched. */
    fun holds(path: String): Boolean {
        val file = File(path).canonicalFile
        return file.isFile && (file.parentFile == receiptsDir.canonicalFile || file.parentFile == manualsDir.canonicalFile)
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

    private companion object {
        const val MIN_FREE_SPACE = 100L shl 20
    }
}
