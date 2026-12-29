package com.luxnova.clipmaster

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*

object Exporter {
    /** Trims, converts to 1080x1920 H.264/AAC MP4 and saves to Movies/LuxNova. */
    suspend fun export(context: Context, source: Uri, clip: Clip, crop: Boolean): Uri {
        val temp = File(context.cacheDir, "clip_${System.currentTimeMillis()}.mp4")
        try {
            withContext(Dispatchers.Main) { transform(context, source, clip, crop, temp) }
            return withContext(Dispatchers.IO) { save(context, temp) }
        } finally {
            temp.delete()
        }
    }

    private suspend fun transform(context: Context, source: Uri, clip: Clip, crop: Boolean, out: File) =
        suspendCancellableCoroutine { cont ->
            val item = MediaItem.Builder().setUri(source).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.startSec * 1000L)
                    .setEndPositionMs((clip.startSec + clip.lengthSec) * 1000L)
                    .build()
            ).build()
            val layout = if (crop) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                         else Presentation.LAYOUT_SCALE_TO_FIT
            val edited = EditedMediaItem.Builder(item).setEffects(
                Effects(listOf(), listOf(Presentation.createForWidthAndHeight(1080, 1920, layout)))
            ).build()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, result: ExportResult) {
                        cont.resume(Unit)
                    }
                    override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                        cont.resumeWithException(e)
                    }
                }).build()
            transformer.start(edited, out.absolutePath)
            cont.invokeOnCancellation { android.os.Handler(context.mainLooper).post { transformer.cancel() } }
        }

    private fun save(context: Context, file: File): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "LuxNova_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LuxNova")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        try {
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }
}
