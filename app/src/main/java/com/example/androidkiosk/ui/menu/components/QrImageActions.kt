package com.example.androidkiosk.ui.menu.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.example.androidkiosk.model.QrImageData

private suspend fun qrBytes(source: String): ByteArray = withContext(Dispatchers.IO) {
    QrImageData.decode(source)
}

suspend fun saveQrImage(context: Context, source: String, orderNumber: String) {
    runCatching {
        val bytes = qrBytes(source)
        val extension = if (source.startsWith("data:image/jpeg;")) "jpg" else "png"
        val mime = if (extension == "jpg") "image/jpeg" else "image/png"
        val name = "TouchOrders-$orderNumber-QR.$extension"
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/TouchOrders")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                context.contentResolver.openOutputStream(uri).use { requireNotNull(it).write(bytes) }
                values.clear(); values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            } else {
                val directory = requireNotNull(context.getExternalFilesDir("Pictures/TouchOrders"))
                directory.mkdirs(); File(directory, name).writeBytes(bytes)
            }
        }
    }.onSuccess { Toast.makeText(context, "QR saved", Toast.LENGTH_SHORT).show() }
        .onFailure { Toast.makeText(context, "Could not save QR", Toast.LENGTH_SHORT).show() }
}

suspend fun shareQrImage(context: Context, source: String, orderNumber: String) {
    runCatching {
        val bytes = qrBytes(source)
        val directory = File(context.cacheDir, "shared_qr").apply { mkdirs() }
        val extension = if (source.startsWith("data:image/jpeg;")) "jpg" else "png"
        val file = File(directory, "TouchOrders-$orderNumber-QR.$extension")
        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = if (extension == "jpg") "image/jpeg" else "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "QR Ph payment for order #$orderNumber")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Share QR Ph code"))
    }.onFailure { Toast.makeText(context, "Could not share QR", Toast.LENGTH_SHORT).show() }
}
