package com.livewalls.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

internal data class BuiltInMedia(
    @RawRes val video: Int,
    @DrawableRes val cover: Int,
    val loops: Boolean = false,
)

internal data class WallClip(
    val id: String,
    val title: String,
    val durationMs: Long,
    val builtIn: BuiltInMedia? = null,
) {
    val isBuiltIn get() = builtIn != null
    val loops get() = builtIn?.loops == true

    fun video(context: Context): Uri = builtIn?.let { resourceUri(context, it.video) }
        ?: Uri.fromFile(File(context.filesDir, "clips/$id.mp4"))

    fun cover(context: Context, sampleSize: Int = 1): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return if (builtIn != null) {
            BitmapFactory.decodeResource(context.resources, builtIn.cover, options)
        } else {
            BitmapFactory.decodeFile(File(context.filesDir, "clips/$id.jpg").path, options)
        }
    }

    private fun resourceUri(context: Context, res: Int) =
        Uri.parse("android.resource://" + context.packageName + "/" + res)

    companion object {
        val builtIns = listOf(
            WallClip("boss-tom", "Boss Tom", 2_500,
                BuiltInMedia(R.raw.boss_tom, R.drawable.boss_tom_cover)),
            WallClip("aurora-tide", "Aurora Tide", 2_800,
                BuiltInMedia(R.raw.aurora_tide, R.drawable.aurora_tide_cover)),
            WallClip("crimson-eclipse", "Crimson Eclipse", 3_000,
                BuiltInMedia(R.raw.crimson_eclipse, R.drawable.crimson_eclipse_cover, loops = true)),
            WallClip("gold-koi", "Gold Koi", 4_000,
                BuiltInMedia(R.raw.gold_koi, R.drawable.gold_koi_cover, loops = true)),
            WallClip("midnight-jellyfish", "Midnight Jellyfish", 4_000,
                BuiltInMedia(R.raw.midnight_jellyfish, R.drawable.midnight_jellyfish_cover, loops = true)),
        )
    }
}

internal data class GalleryVideo(val uri: Uri, val title: String, val durationMs: Long)

internal class ClipLibrary(private val context: Context) {
    private val preferences = context.getSharedPreferences("wallpapers", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "clips")

    fun active() = find(preferences.getString(ACTIVE, null)) ?: WallClip.builtIns.first()

    fun preview() = find(preferences.getString(PENDING, null)) ?: active()

    fun hasStagedClip() = preferences.contains(PENDING)

    fun limitLoops() = preferences.getBoolean(LIMIT_LOOPS, true)

    fun setLimitLoops(enabled: Boolean) {
        preferences.edit().putBoolean(LIMIT_LOOPS, enabled).apply()
    }

    fun stage(clip: WallClip) {
        preferences.edit().putString(PENDING, clip.id).apply()
    }

    fun activate(clip: WallClip) {
        preferences.edit().putString(ACTIVE, clip.id).remove(PENDING).apply()
    }

    fun clearStage() {
        preferences.edit().remove(PENDING).apply()
    }

    fun all(): List<WallClip> {
        val imports = directory.listFiles { file -> file.extension == "json" }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .mapNotNull { readImport(it.nameWithoutExtension) }
        return WallClip.builtIns + imports
    }

    private fun find(id: String?): WallClip? =
        WallClip.builtIns.find { it.id == id } ?: id?.let(::readImport)

    private fun readImport(id: String): WallClip? = runCatching {
        if (!File(directory, "$id.mp4").isFile) return null
        val info = JSONObject(File(directory, "$id.json").readText())
        WallClip(id, info.getString("title"), info.getLong("durationMs"))
    }.getOrNull()

    fun inspect(uri: Uri): GalleryVideo {
        val title = context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.substringBeforeLast(".")
            ?.trim()
            ?.take(80)
            ?.takeUnless { it.isEmpty() || it.all(Char::isDigit) } ?: "Gallery video"

        MediaMetadataRetriever().use { reader ->
            reader.setDataSource(context, uri)
            val duration = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0
            require(duration > 0 && reader.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO
            ) == "yes") { "Choose a readable video from your gallery." }
            return GalleryVideo(uri, title, duration)
        }
    }

    fun saveImport(export: File, title: String, durationMs: Long): WallClip {
        val clip = WallClip(UUID.randomUUID().toString(), title, durationMs)
        check(directory.isDirectory || directory.mkdirs()) { "Couldn't open local video storage." }
        val target = File(directory, "${clip.id}.mp4")
        val cover = File(directory, "${clip.id}.jpg")
        val manifest = File(directory, "${clip.id}.json")
        try {
            export.copyTo(target)
            MediaMetadataRetriever().use { reader ->
                reader.setDataSource(target.path)
                reader.getScaledFrameAtTime(
                    0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    WALLPAPER_WIDTH / 4, WALLPAPER_HEIGHT / 4,
                )?.let { bitmap ->
                    try {
                        cover.outputStream().use {
                            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 87, it))
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
            manifest.writeText(JSONObject()
                .put("title", clip.title)
                .put("durationMs", clip.durationMs)
                .toString())
            return clip
        } catch (error: Exception) {
            manifest.delete()
            cover.delete()
            target.delete()
            throw error
        }
    }

    fun exportToGallery(clip: WallClip) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "${clip.title.replace('/', '-')}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Live Walls")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val destination = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Couldn't create a Gallery video.")
        try {
            val source = resolver.openInputStream(clip.video(context))
                ?: throw IOException("Couldn't open the wallpaper video.")
            source.use { input ->
                val output = resolver.openOutputStream(destination)
                    ?: throw IOException("Couldn't open the Gallery destination.")
                output.use { input.copyTo(it) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            check(resolver.update(destination, values, null, null) == 1)
        } catch (error: Exception) {
            resolver.delete(destination, null, null)
            throw error
        }
    }

    companion object {
        private const val ACTIVE = "active_clip"
        private const val PENDING = "pending_clip"
        private const val LIMIT_LOOPS = "limit_loops"
    }
}
