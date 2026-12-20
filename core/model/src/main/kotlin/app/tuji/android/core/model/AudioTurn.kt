package app.tuji.android.core.model

/** Tracks the current audio turn. App callers serialize claim/attach on the main thread. */
class AudioTurn {
    class Ticket internal constructor()
    private var current: Ticket? = null
    private var superseded: (() -> Unit)? = null
    fun claim(): Ticket {
        val (ticket, cleanup) = synchronized(this) {
            val previous = superseded
            Ticket().also { current = it; superseded = null } to previous
        }
        cleanup?.invoke()
        return ticket
    }
    @Synchronized fun attach(ticket: Ticket, cleanup: () -> Unit): Boolean {
        if (current !== ticket) return false
        superseded = cleanup
        return true
    }
    @Synchronized fun detach(ticket: Ticket) { if (current === ticket) superseded = null }
    @Synchronized fun isCurrent(ticket: Ticket): Boolean = current === ticket
    @Synchronized fun invalidate(ticket: Ticket) { if (current === ticket) { current = null; superseded = null } }
    @Synchronized fun <T> ifCurrent(ticket: Ticket, commit: () -> T): T? = if (current === ticket) commit() else null
}
