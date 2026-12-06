package io.github.hermesgadget.zhop.core.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream

/**
 * The only bridge between Storage Access Framework documents and app state.
 * Composables launch the picker and pass the resulting Uri here; reads and
 * writes happen in a view-model scope so rotation or tab changes cannot cancel
 * a transfer halfway through.
 */
class FileGateway(private val context: Context) {
    data class PickedDocument(val name: String, val bytes: ByteArray)

    fun read(uri: Uri, maxBytes: Long = DEFAULT_MAX_BYTES): PickedDocument? {
        var name = "upload.bin"
        var declaredSize: Long? = null
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let { name = it }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) declaredSize = cursor.getLong(sizeIndex)
                }
            }
        if (declaredSize != null && declaredSize > maxBytes) return null
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        } ?: return null
        return PickedDocument(name, bytes)
    }

    fun write(uri: Uri, bytes: ByteArray): Boolean =
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
        }.getOrDefault(false)

    companion object {
        const val DEFAULT_MAX_BYTES = 200L * 1024L * 1024L
    }
}
