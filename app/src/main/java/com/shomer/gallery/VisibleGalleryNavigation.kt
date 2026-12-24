package com.shomer.gallery

internal sealed interface FolderRowKey {
    data class Folder(val bucketId: Long) : FolderRowKey
    data object Trash : FolderRowKey
}

internal fun focusInRefreshedFolders(target: FolderRowKey?, keys: List<FolderRowKey>): Int? =
    target?.let { keys.indexOf(it).takeIf { index -> index >= 0 } }

internal fun galleryMayBeLimited(loaded: Int, limit: Int): Boolean = loaded >= limit

internal fun galleryShownCount(count: String, mayBeLimited: Boolean): String =
    if (mayBeLimited) "$count shown" else count

internal fun missingGalleryItemStatus(mayBeLimited: Boolean): String =
    if (mayBeLimited) "This photo or video isn't in the loaded list" else "This photo or video is gone"

internal fun galleryEndStatus(mayBeLimited: Boolean): String =
    if (mayBeLimited) "The end of the loaded list" else "This is the last one"
