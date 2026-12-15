package dev.g9.kit

/** Keeps old asynchronous image work from rebinding after a clear. */
internal class ThumbnailEpoch {
    @Volatile private var epoch = 0L
    fun snapshot(): Long = epoch
    fun isCurrent(snapshot: Long): Boolean = epoch == snapshot
    fun invalidate() { epoch++ }
}
