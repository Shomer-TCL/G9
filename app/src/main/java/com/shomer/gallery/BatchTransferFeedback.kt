package com.shomer.gallery

/** Counts only confirmed successes; still stops before attempting the next item on failure. */
internal fun <T> batchTransferFailure(items: List<T>, successVerb: String, operation: (T) -> String?): String? {
    for ((completed, item) in items.withIndex()) {
        val error = try {
            operation(item)
        } catch (e: Exception) {
            "failed: ${e.javaClass.simpleName}"
        }
        if (error != null) {
            return if (items.size <= 1) error else "$successVerb $completed of ${items.size}; stopped: $error"
        }
    }
    return null
}
