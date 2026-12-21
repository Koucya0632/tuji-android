package app.tuji.android.core.model

/** Serializes engine operations and associates the current utterance with its caller. */
class SpeechOwnership {
    class Owner
    data class Start(val started: Boolean, val displaced: String?)
    private data class Utterance(val owner: Owner, val id: String)
    private var current: Utterance? = null
    @Synchronized fun currentId(owner: Owner): String? = current?.takeIf { it.owner === owner }?.id

    @Synchronized fun <T> ifCurrent(owner: Owner, id: String, commit: () -> T): T? =
        if (current == Utterance(owner, id)) commit() else null

    @Synchronized fun start(owner: Owner, id: String, enqueue: () -> Boolean): Start {
        val previous = current
        val next = Utterance(owner, id)
        current = next
        return try {
            val started = enqueue()
            if (!started && current == next) current = previous
            Start(started, if (started) previous?.id else null)
        } catch (error: Throwable) {
            if (current == next) current = previous
            throw error
        }
    }

    @Synchronized fun complete(id: String) {
        if (current?.id == id) current = null
    }

    @Synchronized fun cancel(owner: Owner, id: String, stop: () -> Unit) {
        if (current == Utterance(owner, id)) { current = null; stop() }
    }

    @Synchronized fun stop(owner: Owner, stop: () -> Unit): String? {
        val id = current?.takeIf { it.owner === owner }?.id ?: return null
        current = null
        stop()
        return id
    }

    /** An explicit new audio request may interrupt whatever is currently speaking. */
    @Synchronized fun interrupt(stop: () -> Unit): String? {
        val id = current?.id ?: return null
        current = null
        stop()
        return id
    }
}
