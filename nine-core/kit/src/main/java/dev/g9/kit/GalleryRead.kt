package dev.g9.kit

/** An unreadable or incomplete query is not a successfully empty library. */
sealed interface GalleryRead {
    data class Available(val items: List<GalleryItem>) : GalleryRead
    data object Unavailable : GalleryRead

    /** At UI publication, access can have changed since the worker started. */
    fun itemsIfAllowed(hasAccess: Boolean): List<GalleryItem>? =
        if (hasAccess) (this as? Available)?.items else null
}
