package com.noxideus.noxivision.assistant

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import com.noxideus.noxivision.core.model.Gallery
import com.noxideus.noxivision.core.model.GalleryVideo
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileDescriptor
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The assistant's photos and videos in the phone's gallery (MediaStore): Pictures/Noxi Vision and
 * Movies/Noxi Vision. An app adds its own files there without any permission (Android 10+); each
 * stays hidden while it is written.
 */
@Singleton
class AndroidGallery @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : Gallery {

    override suspend fun savePhoto(bytes: ByteArray, mimeType: String): String? = withContext(Dispatchers.IO) {
        val name = "${fileStem()}.${if (mimeType == "image/heic") "heic" else "jpg"}"
        val resolver = context.contentResolver
        val uri = resolver.insert(
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            pending(name, mimeType, "${Environment.DIRECTORY_PICTURES}/$FOLDER"),
        ) ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException("no output stream")
            resolver.update(uri, published(), null, null)
            name
        } catch (e: IOException) {
            Log.w(TAG, "photo not saved", e)
            resolver.delete(uri, null, null)
            null
        }
    }

    override fun newVideo(): GalleryVideo? {
        val name = "${fileStem()}.mp4"
        val resolver = context.contentResolver
        val uri = resolver.insert(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            pending(name, "video/mp4", "${Environment.DIRECTORY_MOVIES}/$FOLDER"),
        ) ?: return null
        // MediaMuxer seeks back to write the file's index: read and write.
        val file = try {
            resolver.openFileDescriptor(uri, "rw")
        } catch (e: IOException) {
            Log.w(TAG, "video file not opened", e)
            null
        } ?: run {
            resolver.delete(uri, null, null)
            return null
        }
        return PendingVideo(name, uri, file)
    }

    private inner class PendingVideo(
        override val name: String,
        private val uri: Uri,
        private val file: ParcelFileDescriptor,
    ) : GalleryVideo {
        override val fd: FileDescriptor get() = file.fileDescriptor

        override fun publish() {
            close()
            context.contentResolver.update(uri, published(), null, null)
        }

        override fun discard() {
            close()
            context.contentResolver.delete(uri, null, null)
        }

        private fun close() = try {
            file.close()
        } catch (e: IOException) {
            Log.w(TAG, "video file not closed", e)
        }
    }

    private fun pending(name: String, mimeType: String, folder: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }

    private fun published() = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }

    private fun fileStem() = "Noxi_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT))

    private companion object {
        const val TAG = "NoxiVision"
        const val FOLDER = "Noxi Vision"
    }
}
