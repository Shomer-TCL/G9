package com.shomer.gallery

/** Back can open an unsaved-changes sheet. Its repeats must not dismiss that sheet. */
internal fun editorMenuKeyDown(
    isBack: Boolean,
    repeatCount: Int,
    canceled: Boolean,
    handleMenu: () -> Boolean,
): Boolean {
    if (isBack && (repeatCount != 0 || canceled)) return true
    return handleMenu()
}
