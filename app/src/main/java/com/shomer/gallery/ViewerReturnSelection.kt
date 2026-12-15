package com.shomer.gallery

/** A viewer result belongs to the next fresh browse load, rather than an outdated result. */
internal class ViewerReturnSelection {
    private var target: Long? = null

    fun set(id: Long?) {
        target = id?.takeIf { it != 0L }
    }

    fun resolve(stale: Boolean, previous: Long?, present: Set<Long>): Long? {
        if (!stale) {
            val requested = target
            target = null
            if (requested != null && requested in present) return requested
        }
        return previous?.takeIf { it in present }
    }
}
