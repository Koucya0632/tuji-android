package app.tuji.android.core.scenes

/** Short synchronous commit boundary; callbacks must only schedule cleanup. */
class AttemptLease {
    private var valid = true
    private val invalidated = mutableListOf<() -> Unit>()

    @Synchronized fun <T> ifValid(commit: () -> T): T? = if (valid) commit() else null

    fun onInvalidated(callback: () -> Unit) {
        val callNow = synchronized(this) {
            if (valid) { invalidated += callback; false } else true
        }
        if (callNow) callback()
    }

    fun invalidate() {
        val callbacks = synchronized(this) {
            if (!valid) return
            valid = false
            invalidated.toList().also { invalidated.clear() }
        }
        callbacks.forEach { it() }
    }
}
