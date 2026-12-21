package app.tuji.android.core.scenes

/** Identity of the currently submitted playback, independent of screen disposal order. */
class PlaybackGeneration<O : Any> {
    class Ticket<O : Any> internal constructor(val owner: O)
    private var current: Ticket<O>? = null
    @Synchronized fun begin(owner: O): Ticket<O> = Ticket(owner).also { current = it }
    @Synchronized fun isCurrent(ticket: Ticket<O>): Boolean = current === ticket
    @Synchronized fun end(ticket: Ticket<O>): Boolean {
        if (current !== ticket) return false
        current = null
        return true
    }
}
