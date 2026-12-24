package com.shomer.gallery

/** Pending UI continuation owned by one Activity instance, never saved or transferred. */
class WriteApproval {
    private var pending: (() -> Unit)? = null
    private var declined: (() -> Unit)? = null
    private var destroyed = false

    fun begin(onDeclined: () -> Unit = {}, onApproved: () -> Unit): Boolean {
        if (destroyed || pending != null) return false
        pending = onApproved
        declined = onDeclined
        return true
    }

    fun complete(approved: Boolean) {
        val work = if (approved) pending else declined
        cancel()
        if (!destroyed) work?.invoke()
    }

    /** Forgets the change, saying nothing: the question never reached the user. */
    fun cancel() {
        pending = null
        declined = null
    }

    fun destroy() {
        destroyed = true
        cancel()
    }
}
