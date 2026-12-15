package com.shomer.gallery

/** A smaller preview is not a substitute for rendering the source before replacing it. */
internal fun <T> editorSaveSource(overwrite: Boolean, rendered: T?, previewFallback: () -> T?): T? =
    if (rendered != null || overwrite) rendered else previewFallback()
