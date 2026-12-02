package com.livewalls.app

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val WALLPAPER_WIDTH = 1440
internal const val WALLPAPER_HEIGHT = 3120
internal val WALLPAPER_ASPECT_RATIO = WALLPAPER_WIDTH.toFloat() / WALLPAPER_HEIGHT

internal fun videoSegment(uri: Uri, startMs: Long, lengthMs: Long): MediaItem =
    MediaItem.Builder().setUri(uri).setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(startMs + lengthMs)
            .build()
    ).build()

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun renderClip(context: Context, item: MediaItem, destination: File) =
    suspendCancellableCoroutine { continuation ->
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    if (continuation.isActive) continuation.resumeWithException(exportException)
                }
            }).build()
        val video = EditedMediaItem.Builder(item)
            .setRemoveAudio(true)
            .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(
                WALLPAPER_WIDTH, WALLPAPER_HEIGHT, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            ))))
            .build()

        // Called from the activity's main-thread coroutine, including cancellation.
        continuation.invokeOnCancellation { transformer.cancel() }
        transformer.start(video, destination.path)
    }
