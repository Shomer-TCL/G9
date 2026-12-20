package com.shomer.gallery

/** Main-thread ownership for navigation and automatically started viewer controls. */
internal class ViewerLifetime {
    data class Read(val selection: Long, val request: Long)

    var selection = 0L
        private set
    private var request = 0L
    private var inForeground = false

    fun showNewSelection() { selection++ }
    fun startRead(): Read = Read(selection, ++request)
    fun owns(read: Read): Boolean = read.selection == selection && read.request == request
    fun resume() { inForeground = true }
    fun pause() { inForeground = false }
    fun canStartAutomatically(finishing: Boolean, destroyed: Boolean): Boolean =
        inForeground && !finishing && !destroyed
}
