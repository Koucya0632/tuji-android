package app.tuji.android.core.model

import java.util.concurrent.ConcurrentHashMap

/** Associates a handle's pending request and eventual engine ID as one generation. */
class ClipOwners {
    data class State(val ticket: AudioTurn.Ticket, val id: String? = null)
    private val states = ConcurrentHashMap<SpeechOwnership.Owner, State>()
    fun begin(owner: SpeechOwnership.Owner, ticket: AudioTurn.Ticket) { states[owner] = State(ticket) }
    fun setId(owner: SpeechOwnership.Owner, ticket: AudioTurn.Ticket, id: String) {
        states.computeIfPresent(owner) { _, state -> if (state.ticket === ticket) state.copy(id = id) else state }
    }
    fun capture(owner: SpeechOwnership.Owner): State? = states[owner]
    fun take(owner: SpeechOwnership.Owner, captured: State): State? {
        var taken: State? = null
        states.computeIfPresent(owner) { _, state ->
            if (state.ticket === captured.ticket) { taken = state; null } else state
        }
        return taken
    }
}
