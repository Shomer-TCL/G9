package com.shomer.gallery

import android.content.Intent
import dev.g9.kit.GalleryRead
import dev.g9.kit.GalleryStore
import android.content.Context
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Which photos and videos a list or the viewer walks through: all of them, one folder, or the
 *  trash. Travels between screens as intent extras. */
sealed interface Scope {
    val title: String

    data object All : Scope {
        override val title = "Photos and videos"
    }

    data class Folder(val bucketId: Long, val name: String) : Scope {
        override val title get() = name
    }

    /** A user-visible type category, not a physical directory. Matches the old grouped screen. */
    data class Category(val name: String, val recentLimited: Boolean) : Scope {
        override val title get() = name
    }

    data object Trash : Scope {
        override val title = "Trash"
    }

    /** Blocking, like [GalleryStore.load]. */
    fun load(context: Context): GalleryRead = when (this) {
        All -> GalleryStore.load(context, limit = queryLimit)
        is Folder -> GalleryStore.load(context, bucketId = bucketId, limit = queryLimit)
        is Category -> when (val result = GalleryStore.load(context, limit = queryLimit)) {
            is GalleryRead.Available -> GalleryRead.Available(result.items.filter { dev.g9.kit.typeSection(it) == name })
            GalleryRead.Unavailable -> result
        }
        Trash -> GalleryStore.load(context, trashed = true, limit = queryLimit)
    }

    fun putInto(intent: Intent): Intent = when (this) {
        All -> intent.putExtra(EXTRA_SCOPE, "all")
        is Folder -> intent.putExtra(EXTRA_SCOPE, "folder").putExtra(EXTRA_BUCKET, bucketId).putExtra(EXTRA_NAME, name)
        is Category -> intent.putExtra(EXTRA_SCOPE, "category").putExtra(EXTRA_NAME, name)
            .putExtra(EXTRA_LIMITED, recentLimited)
        Trash -> intent.putExtra(EXTRA_SCOPE, "trash")
    }

    companion object {
        private const val EXTRA_SCOPE = "scope"
        private const val EXTRA_BUCKET = "bucket_id"
        private const val EXTRA_LIMITED = "category_limited"
        private const val EXTRA_NAME = "bucket_name"

        fun from(intent: Intent): Scope = when (intent.getStringExtra(EXTRA_SCOPE)) {
            "folder" -> Folder(intent.getLongExtra(EXTRA_BUCKET, 0L), intent.getStringExtra(EXTRA_NAME).orEmpty())
            "category" -> Category(intent.getStringExtra(EXTRA_NAME).orEmpty(), intent.getBooleanExtra(EXTRA_LIMITED, false))
            "trash" -> Trash
            else -> All
        }
    }
}

internal val Scope.queryLimit: Int
    get() = if (this == Scope.All || this is Scope.Category) GalleryStore.RECENT_LIMIT else GalleryStore.ALL_LIMIT

/** "gone in 12 days" for something in the trash, as Android will delete it on its own. */
fun trashExpiry(expiresAtMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    if (expiresAtMs <= 0) return ""
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val expiryDate = Instant.ofEpochMilli(expiresAtMs).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(today, expiryDate)
    return when {
        days <= 0 -> "gone today"
        days == 1L -> "gone tomorrow"
        else -> "gone in $days days"
    }
}

/** The MIME type a share intent carries for these items: exact for one, a wildcard for several,
 *  so the share sheet offers only apps that take them. */
fun shareType(mimeTypes: List<String>): String = when {
    mimeTypes.isEmpty() -> "*/*"
    mimeTypes.size == 1 -> mimeTypes.first().trim().ifEmpty { "*/*" }
    mimeTypes.all { it.startsWith("image/") } -> "image/*"
    mimeTypes.all { it.startsWith("video/") } -> "video/*"
    else -> "*/*"
}
