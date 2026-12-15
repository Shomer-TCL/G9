package com.shomer.gallery

/** Pending UI continuation owned by one Activity instance, never saved or transferred. */
class WriteApproval {
    private var pending: (() -> Unit)? = null
    private var destroyed = false

    fun begin(onApproved: () -> Unit): Boolean {
        if (destroyed || pending != null) return false
        pending = onApproved
        return true
    }

    fun complete(approved: Boolean) {
        val work = pending
        pending = null
        if (approved && !destroyed) work?.invoke()
    }

    fun destroy() {
        destroyed = true
        pending = null
    }
}
