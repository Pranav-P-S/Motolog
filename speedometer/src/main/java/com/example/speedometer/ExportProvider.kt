package com.example.speedometer

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Lends exported files to the app the user shares them with. Not exported: access is granted one file at a time. */
class ExportProvider : ContentProvider() {
    override fun onCreate() = true

    private fun file(uri: Uri) =
        folder(context!!).listFiles().orEmpty().find { it.name == uri.lastPathSegment } ?: throw FileNotFoundException("$uri")

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor {
        val file = file(uri)
        val wanted = columns ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(wanted, 1).apply {
            addRow(wanted.map {
                when (it) {
                    OpenableColumns.DISPLAY_NAME -> file.name
                    OpenableColumns.SIZE -> file.length()
                    else -> null
                }
            })
        }
    }

    override fun getType(uri: Uri) =
        TripExport.entries.find { uri.lastPathSegment.orEmpty().endsWith(".${it.extension}") }?.mime ?: "application/octet-stream"

    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0

    companion object {
        private const val KEEP = 24 * 60 * 60 * 1000L // ms; long enough for a slow upload

        private fun folder(context: Context) = File(context.cacheDir, "export")

        /** An empty file to fill and then share. Also clears out old ones. */
        fun newFile(context: Context, name: String): File {
            val folder = folder(context)
            folder.mkdirs()
            val now = System.currentTimeMillis()
            for (old in folder.listFiles().orEmpty()) if (now - old.lastModified() > KEEP) old.delete()
            return File(folder, name)
        }

        fun shareIntent(context: Context, file: File, mime: String): Intent {
            val uri = Uri.Builder().scheme("content").authority("${context.packageName}.export").appendPath(file.name).build()
            return Intent(Intent.ACTION_SEND)
                .setType(mime)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, file.name)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri(file.name, uri) } // lets the app chooser show the name too
        }
    }
}
