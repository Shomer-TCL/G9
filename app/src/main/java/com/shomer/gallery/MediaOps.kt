package com.shomer.gallery

import android.app.WallpaperManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryStore
import java.io.File

/** The changes G9 makes to photos and videos: rotate, save an edit, rename, copy, move, set as
 *  wallpaper, and (Android 10 only, which has no trash) delete. Blocking: run on a background
 *  thread. Each returns null when it worked, else a short reason to show in the hint bar.
 *
 *  On Android 11+ the caller first gets the user's yes through [WriteGate] (Android's own
 *  "allow G9 to modify" prompt) for anything that changes an existing file. On Android 10 G9
 *  holds the old storage write permission (legacy storage) and works on the files directly,
 *  then asks the media scanner to catch up. */
object MediaOps {

    private val Q = Build.VERSION.SDK_INT < 30

    // ── Rotate ──────────────────────────────────────────────────────────────────────────────

    /** Turns a photo a quarter turn. JPEGs only get their orientation tag changed (no loss of
     *  quality); PNG and WebP are turned and written again. */
    fun rotate(context: Context, item: GalleryItem, clockwise: Boolean): String? {
        if (item.isVideo) return "videos can't be turned"
        val uri = GalleryStore.contentUri(item)
        return try {
            if (item.mimeType == "image/jpeg") {
                context.contentResolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                    val exif = ExifInterface(pfd.fileDescriptor)
                    val now = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                    exif.setAttribute(ExifInterface.TAG_ORIENTATION, turned(now, clockwise).toString())
                    exif.saveAttributes()
                } ?: return "couldn't open the photo"
                rescan(context, item.path)
                null
            } else {
                val format = formatFor(item.mimeType) ?: return "can only turn JPEG, PNG and WebP"
                val bitmap = decodeFull(context, uri, requireUnsampled = true, maxPixels = EDIT_PIXELS)
                    ?: return "couldn't turn this photo at full size; the original is unchanged"
                try {
                    val matrix = Matrix().apply { postRotate(if (clockwise) 90f else -90f) }
                    val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                    try {
                        writeOver(context, item, turned, format)
                    } finally {
                        if (turned !== bitmap) turned.recycle()
                    }
                } catch (_: OutOfMemoryError) {
                    "not enough memory to turn the photo"
                } finally {
                    bitmap.recycle()
                }
            }
        } catch (e: Exception) {
            Log.w("G9", "rotate", e)
            "couldn't turn it: ${reason(e)}"
        }
    }

    /** The EXIF orientation after a quarter turn, mirrored ones included. */
    fun turned(orientation: Int, clockwise: Boolean): Int {
        val cw = mapOf(1 to 6, 6 to 3, 3 to 8, 8 to 1, 2 to 7, 7 to 4, 4 to 5, 5 to 2)
        return if (clockwise) {
            cw[orientation] ?: 6
        } else {
            cw.entries.firstOrNull { it.value == orientation }?.key ?: 8
        }
    }

    // ── Saving an edit ──────────────────────────────────────────────────────────────────────

    /** A new file: where it is, or in [error] why there is none. */
    class Saved(val error: String?, val id: Long = -1, val name: String = "", val folder: String = "")

    /** Writes [bitmap] as a new photo next to [item] ("name_edit.jpg"), or in Pictures when
     *  Android keeps apps from adding photos to that folder (Download, for one). */
    fun saveCopy(context: Context, item: GalleryItem, bitmap: Bitmap): Saved {
        val format = formatFor(item.mimeType) ?: Bitmap.CompressFormat.JPEG
        val mime = mimeFor(format)
        val folder = relativePathOf(context, item) ?: "Pictures/"
        val base = baseName(item.displayName).ifEmpty { "photo" } + "_edit"
        fun into(place: String) =
            insertAndWrite(context, place, uniqueName(place, base, extensionFor(format)), mime, false) { out ->
                bitmap.compress(format, quality(format), out)
            }
        val saved = into(folder)
        return if (saved.error == null || folder == "Pictures/") saved else into("Pictures/")
    }

    /** Writes [bitmap] over [item] itself. On Android 11+ only after [WriteGate]'s yes. */
    fun saveOver(context: Context, item: GalleryItem, bitmap: Bitmap): String? {
        val format = formatFor(item.mimeType) ?: return "can only save over JPEG, PNG and WebP; save as a copy"
        return try {
            writeOver(context, item, bitmap, format, normalizeJpeg = item.mimeType == "image/jpeg")
        } catch (e: Exception) {
            Log.w("G9", "save over", e)
            "couldn't save: ${reason(e)}"
        }
    }

    private fun writeOver(
        context: Context,
        item: GalleryItem,
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        normalizeJpeg: Boolean = false,
    ): String? {
        val staged = File.createTempFile("g9-replacement-", ".tmp", context.cacheDir)
        try {
            // Finish encoding before opening the original in truncating mode.
            staged.outputStream().use { out ->
                if (!bitmap.compress(format, quality(format), out)) return "couldn't prepare the photo; original unchanged"
            }
            if (normalizeJpeg) {
                // Keep the original's date, camera and (if Android lets G9 read it) location.
                val original = try {
                    context.contentResolver.openInputStream(GalleryStore.contentUri(item))?.use { ExifInterface(it) }
                } catch (e: Exception) {
                    Log.w("G9", "read exif", e)
                    null
                }
                val exif = ExifInterface(staged.absolutePath)
                if (original != null) {
                    for (tag in KEPT_EXIF_TAGS) original.getAttribute(tag)?.let { exif.setAttribute(tag, it) }
                }
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                exif.saveAttributes()
            }
            if (staged.length() == 0L) return "couldn't prepare the photo; original unchanged"
            val uri = GalleryStore.contentUri(item)
            staged.inputStream().use { input ->
                // Providers do not promise atomic replacement once this stream is opened.
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    input.copyTo(out)
                } ?: return "couldn't open the photo"
            }
            rescan(context, item.path)
            return null
        } finally {
            staged.delete()
        }
    }

    // ── Rename, move, copy ──────────────────────────────────────────────────────────────────

    /** Renames to [newBase] keeping the file's own extension. */
    fun rename(context: Context, item: GalleryItem, newBase: String): String? {
        val base = newBase.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_")
        if (base.isEmpty()) return "the name is empty"
        val name = base + extensionOf(item.displayName)
        if (name == item.displayName) return null
        return if (Q) {
            val from = item.path?.let(::File) ?: return "can't find the file"
            val to = File(from.parentFile, name)
            if (to.exists()) return "there is already a $name"
            if (!from.renameTo(to)) return "couldn't rename it"
            rescan(context, from.path, to.path)
            null
        } else {
            update(context, item, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) })
        }
    }

    /** Moves into [folder], a MediaStore relative path such as "DCIM/Camera/". */
    fun move(context: Context, item: GalleryItem, folder: String): String? {
        if (relativePathOf(context, item) == folder) return "it's already there"
        return if (Q) {
            val from = item.path?.let(::File) ?: return "can't find the file"
            val dir = File(root(), folder).apply { mkdirs() }
            val to = File(dir, item.displayName.ifEmpty { from.name })
            if (to.exists()) return "there is already a ${to.name} there"
            if (!from.renameTo(to)) return "couldn't move it"
            rescan(context, from.path, to.path)
            null
        } else {
            // A name already taken there gets a number, as a copy does.
            val name = uniqueName(folder, baseName(item.displayName), extensionOf(item.displayName))
            update(
                context,
                item,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                    if (name != item.displayName) put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                },
            )
        }
    }

    /** Copies into [folder], keeping the name (or "name (2)" when taken). Needs no write prompt:
     *  the copy is G9's own. */
    fun copy(context: Context, item: GalleryItem, folder: String): String? {
        val name = uniqueName(folder, baseName(item.displayName).ifEmpty { "copy" }, extensionOf(item.displayName))
        return insertAndWrite(context, folder, name, item.mimeType, item.isVideo) { out ->
            context.contentResolver.openInputStream(GalleryStore.contentUri(item))?.use { it.copyTo(out, 64 * 1024) } != null
        }.error
    }

    /** Where photos and videos already are, plus the usual places, as relative paths. Android
     *  lets photos live under DCIM/ and Pictures/, videos under DCIM/, Movies/ and Pictures/. */
    @Suppress("DEPRECATION")
    fun folderChoices(context: Context, isVideo: Boolean): List<String> {
        val found = linkedSetOf<String>()
        try {
            context.contentResolver.query(
                GalleryStore.CHANGES,
                arrayOf(MediaStore.MediaColumns.RELATIVE_PATH),
                "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?, ?)",
                arrayOf(
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                ),
                null,
            )?.use { c -> while (c.moveToNext()) c.getString(0)?.let { found += it } }
        } catch (e: Exception) {
            Log.w("G9", "folders", e)
        }
        found += listOf("DCIM/Camera/", "Pictures/", if (isVideo) "Movies/" else "DCIM/")
        val allowed = if (isVideo) listOf("DCIM/", "Movies/", "Pictures/") else listOf("DCIM/", "Pictures/")
        return found.filter { path -> allowed.any { path.startsWith(it) } }.sortedBy { it.lowercase() }
    }

    // ── Wallpaper ───────────────────────────────────────────────────────────────────────────

    const val WALL_HOME = 1
    const val WALL_LOCK = 2
    const val WALL_BOTH = 3

    fun setWallpaper(context: Context, item: GalleryItem, which: Int): String? {
        if (item.isVideo) return "only a photo can be the wallpaper"
        return try {
            val flags = (if (which and WALL_HOME != 0) WallpaperManager.FLAG_SYSTEM else 0) or
                (if (which and WALL_LOCK != 0) WallpaperManager.FLAG_LOCK else 0)
            val manager = WallpaperManager.getInstance(context)
            if (!manager.isWallpaperSupported || !manager.isSetWallpaperAllowed) return "this phone doesn't allow changing the wallpaper"
            // Decoded upright first: the wallpaper service ignores a JPEG's orientation tag.
            val bitmap = decodeFull(context, GalleryStore.contentUri(item), maxSide = 2048) ?: return "couldn't read the photo"
            manager.setBitmap(bitmap, null, true, flags)
            null
        } catch (e: Exception) {
            Log.w("G9", "wallpaper", e)
            "couldn't set it: ${reason(e)}"
        }
    }

    // ── Delete (Android 10) ─────────────────────────────────────────────────────────────────

    /** Android 10 has no trash: removes [items] for good, after the caller's own confirm.
     *  @return how many went. */
    fun deleteNow(context: Context, items: List<GalleryItem>): Int = items.count { item ->
        try {
            if (context.contentResolver.delete(GalleryStore.contentUri(item), null, null) > 0) {
                true
            } else {
                val file = item.path?.let(::File)
                (file?.delete() == true).also { if (it) rescan(context, file!!.path) }
            }
        } catch (e: Exception) {
            Log.w("G9", "delete", e)
            val file = item.path?.let(::File)
            (file?.delete() == true).also { if (it) rescan(context, file!!.path) }
        }
    }

    /** What went wrong, in words where the usual causes are known. */
    fun reason(e: Exception): String = when {
        e is SecurityException -> "Android didn't allow it"
        e is java.io.FileNotFoundException -> "the file can't be opened"
        e.message?.contains("ENOSPC") == true -> "the phone's storage is full"
        e is IllegalArgumentException -> "Android doesn't take this kind of file there"
        else -> e.javaClass.simpleName
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────────────────

    @Suppress("DEPRECATION")
    private fun root(): File = Environment.getExternalStorageDirectory()

    fun relativePathOf(context: Context, item: GalleryItem): String? = try {
        context.contentResolver.query(GalleryStore.contentUri(item), arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    private fun update(context: Context, item: GalleryItem, values: ContentValues): String? = try {
        if (context.contentResolver.update(GalleryStore.contentUri(item), values, null, null) > 0) null else "Android didn't change it"
    } catch (e: IllegalStateException) {
        // MediaStore refuses a name already taken in that folder this way.
        Log.w("G9", "update", e)
        "a file with that name is already there"
    } catch (e: Exception) {
        Log.w("G9", "update", e)
        "Android refused: ${reason(e)}"
    }

    private fun insertAndWrite(
        context: Context,
        folder: String,
        name: String,
        mime: String,
        isVideo: Boolean,
        write: (java.io.OutputStream) -> Boolean,
    ): Saved {
        val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        var uri: Uri? = null
        return try {
            uri = resolver.insert(collection, values) ?: return Saved("Android wouldn't make the file")
            val ok = resolver.openOutputStream(uri)?.use(write) ?: false
            if (!ok) {
                resolver.delete(uri, null, null)
                return Saved("couldn't write the file")
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            Saved(null, ContentUris.parseId(uri), name, folder)
        } catch (e: Exception) {
            Log.w("G9", "insert", e)
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            Saved("couldn't save: ${reason(e)}")
        }
    }

    /** "name.jpg", or "name (2).jpg" when that's taken in [folder]. Checked on the files
     *  themselves where they can be seen (always on Android 10); Android 11+ also renames on
     *  its own when a name is taken. */
    private fun uniqueName(folder: String, base: String, ext: String): String {
        val dir = File(root(), folder)
        var name = base + ext
        var n = 2
        while (runCatching { File(dir, name).exists() }.getOrDefault(false) && n < 1000) {
            name = "$base ($n)$ext"
            n++
        }
        return name
    }

    fun baseName(name: String): String = name.substringBeforeLast('.', name)

    fun extensionOf(name: String): String = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }

    private fun formatFor(mime: String): Bitmap.CompressFormat? = when (mime) {
        "image/jpeg" -> Bitmap.CompressFormat.JPEG
        "image/png" -> Bitmap.CompressFormat.PNG
        "image/webp" -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        else -> null
    }

    private fun mimeFor(format: Bitmap.CompressFormat): String = when (format) {
        Bitmap.CompressFormat.PNG -> "image/png"
        Bitmap.CompressFormat.JPEG -> "image/jpeg"
        else -> "image/webp"
    }

    private fun extensionFor(format: Bitmap.CompressFormat): String = when (format) {
        Bitmap.CompressFormat.PNG -> ".png"
        Bitmap.CompressFormat.JPEG -> ".jpg"
        else -> ".webp"
    }

    private fun quality(format: Bitmap.CompressFormat) = if (format == Bitmap.CompressFormat.PNG) 100 else 92

    /** The photo upright (EXIF applied), whole or sampled down to about [maxSide]. */
    internal const val EDIT_PIXELS = 8_000_000L

    /** EXIF tags copied from the original when a JPEG is saved over. */
    private val KEPT_EXIF_TAGS = arrayOf(
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
    )

    fun decodeFull(
        context: Context, uri: Uri, maxSide: Int = 0,
        requireUnsampled: Boolean = false, maxPixels: Long = Long.MAX_VALUE,
    ): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            var sample = if (maxSide > 0) GalleryStore.sampleSize(info.size, maxSide) else 1
            fun sampledSize(dimension: Int) = (dimension.toLong() + sample - 1) / sample
            while (sampledSize(info.size.width) * sampledSize(info.size.height) > maxPixels) {
                if (requireUnsampled) throw WouldDownsample()
                sample *= 2
            }
            if (requireUnsampled && sample != 1) throw WouldDownsample()
            if (sample > 1) decoder.setTargetSampleSize(sample)
        }
    } catch (_: WouldDownsample) {
        null
    } catch (e: Exception) {
        Log.w("G9", "decode", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w("G9", "decode: out of memory", e)
        null
    }

    private class WouldDownsample : RuntimeException()

    private fun rescan(context: Context, vararg paths: String?) {
        val real = paths.filterNotNull()
        if (real.isNotEmpty()) MediaScannerConnection.scanFile(context, real.toTypedArray(), null, null)
    }
}
