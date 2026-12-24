package com.shomer.gallery

/** Metadata is optional. A canceled request remains canceled, not an empty metadata record. */
internal inline fun <T> readOptionalMetadata(
    isCancellation: (RuntimeException) -> Boolean,
    read: () -> T?
): T? = try {
    read()
} catch (e: RuntimeException) {
    if (isCancellation(e)) throw e
    null
}

internal enum class ShareLaunch { OPENED, NO_HANDLER, DENIED, TOO_MANY }

internal inline fun launchShare(
    isNoHandler: (RuntimeException) -> Boolean,
    launch: () -> Unit
): ShareLaunch = try {
    launch()
    ShareLaunch.OPENED
} catch (_: SecurityException) {
    ShareLaunch.DENIED
} catch (e: RuntimeException) {
    if (isNoHandler(e)) ShareLaunch.NO_HANDLER else throw e
}
