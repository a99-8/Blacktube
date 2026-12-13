package com.blacktube.app.download

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.blacktube.app.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageSpace(val freeBytes: Long, val totalBytes: Long) {
    val usedFraction get() = if (totalBytes > 0) (1f - freeBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/** Moves finished downloads into the user-selected SAF folder or the app's default media folder. */
class DownloadStorage(private val context: Context, private val settings: SettingsRepository) {

    /** Returns the stored location: a `content://` document uri or an absolute file path. */
    suspend fun save(src: File, baseName: String): String = withContext(Dispatchers.IO) {
        val ext = src.extension
        val treeUri = settings.currentTreeUri()
        if (treeUri != null) {
            val dir = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
            if (dir != null && dir.canWrite()) {
                val mime = if (ext == "mp3") "audio/mpeg" else "video/mp4"
                dir.findFile("$baseName.$ext")?.delete()
                val doc = dir.createFile(mime, baseName) ?: error("Cannot create file in selected folder")
                context.contentResolver.openOutputStream(doc.uri)!!.use { out -> src.inputStream().use { it.copyTo(out) } }
                return@withContext doc.uri.toString()
            }
        }
        val type = if (ext == "mp3") Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val dest = File(context.getExternalFilesDir(type) ?: context.filesDir, "$baseName.$ext")
        src.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(if (ext == "mp3") "audio/mpeg" else "video/mp4"), null)
        dest.absolutePath
    }

    /** Free/total space of the volume downloads are saved to (falls back to internal storage when it cannot be resolved). */
    suspend fun space(): StorageSpace = withContext(Dispatchers.IO) {
        val dir = destinationVolume() ?: context.filesDir
        runCatching { android.os.StatFs(dir.path).let { StorageSpace(it.availableBytes, it.totalBytes) } }.getOrDefault(StorageSpace(Long.MAX_VALUE, 0))
    }

    /** Free space on the volume that receives the final file (null = unknown, e.g. a cloud SAF provider). */
    suspend fun destinationFreeBytes(): Long? = withContext(Dispatchers.IO) {
        val treeUri = settings.currentTreeUri()
        if (treeUri != null && safVolume(treeUri) == null) null
        else runCatching { android.os.StatFs((destinationVolume() ?: context.filesDir).path).availableBytes }.getOrNull()
    }

    private suspend fun destinationVolume(): File? = settings.currentTreeUri()?.let { safVolume(it) }
        ?: context.getExternalFilesDir(null)

    /** Maps a SAF tree on local storage ("primary:Music" or "1234-ABCD:Music") to its volume root. */
    private fun safVolume(treeUri: String): File? {
        val volume = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(treeUri)).substringBefore(':') }.getOrNull() ?: return null
        return if (volume == "primary") Environment.getExternalStorageDirectory() else File("/storage/$volume").takeIf { it.exists() }
    }
}
