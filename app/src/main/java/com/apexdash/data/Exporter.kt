package com.apexdash.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream

object Exporter {
    /**
     * Saves a file where you can get at it from a USB stick or file manager:
     * Download/Apex on Android 10+, otherwise the app's external files folder.
     * Returns a human-readable location.
     */
    fun save(context: Context, fileName: String, mime: String, write: (OutputStream) -> Unit): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Apex")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Couldn't create $fileName")
            resolver.openOutputStream(uri)?.use(write) ?: throw IllegalStateException("Couldn't write $fileName")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Download/Apex/$fileName"
        }
        val dir = File(context.getExternalFilesDir(null), "exports").apply { mkdirs() }
        File(dir, fileName).outputStream().use(write)
        return "${dir.absolutePath}/$fileName"
    }
}
