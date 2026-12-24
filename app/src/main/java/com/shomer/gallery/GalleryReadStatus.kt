package com.shomer.gallery

/** Copies the options that Android actually offers without changing the permissions requested. */
internal fun galleryReadAccessCopy(platformSdk: Int): String {
    val intro = "Gallery needs access to show the photos and videos on this phone. Nothing leaves the phone unless you share it."
    return if (platformSdk >= 34) "$intro\n\nYou can allow all of them, or pick some."
    else "$intro\n\nYou can allow access or decline."
}

internal fun galleryBrowseStatus(loaded: Boolean, hasRows: Boolean, unavailable: Boolean, trash: Boolean): String? =
    when {
        !loaded -> "Loading…"
        hasRows -> null
        unavailable -> "Couldn't load photos or videos"
        trash -> "The trash is empty"
        else -> "No photos or videos here"
    }
