package com.shomer.gallery

/** Main-thread ownership of one destination sheet, independent of the background query. */
internal class FolderPickerRequests {
    class Request internal constructor(internal val ids: List<Long>)

    private var active: Request? = null

    fun begin(ids: List<Long>): Request = Request(ids.toList()).also { active = it }

    fun cancel() {
        active = null
    }

    fun accepts(request: Request, currentIds: List<Long>, canUsePicker: Boolean): Boolean =
        active === request && canUsePicker && request.ids == currentIds

    fun consume(request: Request, currentIds: List<Long>, canUsePicker: Boolean): Boolean {
        if (!accepts(request, currentIds, canUsePicker)) return false
        cancel()
        return true
    }
}
