package app.tuji.android.study

import app.tuji.android.core.model.SpeechResult
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechCompletionsTest {
    @Test fun `fake engine completion error rejection stop and cancellation are distinct and once only`() {
        val events = SpeechCompletions()
        val results = mutableListOf<Pair<String, SpeechResult>>()
        fun register(id: String) = events.register(id) { results += id to it }
        register("done"); register("error"); register("enqueue"); register("stop"); register("cancel")
        events.done("done")
        events.error("error") // engine onError
        events.enqueue("enqueue") { false } // fake engine rejects before start
        events.stopped("stop")
        events.cancel("cancel")
        listOf("done", "error", "enqueue", "stop", "cancel").forEach { events.done(it) }
        assertEquals(listOf(
            "done" to SpeechResult.Finished,
            "error" to SpeechResult.Failed,
            "enqueue" to SpeechResult.Failed,
            "stop" to SpeechResult.Interrupted,
        ), results)
    }
}
