package app.tuji.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class SpeechOwnershipTest {
    @Test fun staleOwnerAndCompletionCannotStopReplacement() {
        val gate = SpeechOwnership()
        val a = SpeechOwnership.Owner()
        val b = SpeechOwnership.Owner()
        var stops = 0
        gate.start(a, "a1") { true }
        gate.start(b, "b1") { true }
        gate.cancel(a, "a1") { stops++ }
        gate.complete("a1")
        gate.stop(a) { stops++ }
        assertEquals(0, stops)
        gate.stop(b) { stops++ }
        assertEquals(1, stops)
    }

    @Test fun failedStartRetainsOwnerAndReplayHasFreshIdentity() {
        val gate = SpeechOwnership()
        val a = SpeechOwnership.Owner()
        val b = SpeechOwnership.Owner()
        var stops = 0
        gate.start(a, "a1") { true }
        gate.start(b, "bad") { false }
        gate.stop(a) { stops++ }
        gate.start(a, "a2") { true }
        gate.cancel(a, "a1") { stops++ }
        gate.complete("a1")
        gate.stop(a) { stops++ }
        assertEquals(2, stops)
    }

    @Test fun `replacement returns displaced id and explicit interrupt does not revive old owners`() {
        val gate = SpeechOwnership()
        val a = SpeechOwnership.Owner()
        val b = SpeechOwnership.Owner()
        val spoken = mutableListOf<String>()
        val finished = mutableListOf<String>()
        fun start(owner: SpeechOwnership.Owner, id: String, language: String, rate: Float) {
            val result = gate.start(owner, id) {
                spoken += "$id:$language:$rate"
                true
            }
            result.displaced?.let(finished::add)
        }
        start(a, "slow", "ja", 0.6f)
        start(b, "normal", "en-AU", 1f)
        gate.complete("slow")
        gate.cancel(a, "slow") { fail("old cancellation stopped the replacement") }
        assertEquals(listOf("slow"), finished)
        assertEquals(listOf("slow:ja:0.6", "normal:en-AU:1.0"), spoken)
        var stops = 0
        assertEquals("normal", gate.interrupt { stops++ })
        assertEquals(1, stops)
        gate.stop(a) { fail("old owner stopped a later turn") }
        start(a, "replay", "ja", 1f)
        gate.stop(b) { fail("old owner stopped replay") }
        gate.stop(a) { stops++ }
        assertEquals(2, stops)
    }

    @Test fun `engine completion during enqueue leaves no active owner`() {
        val gate = SpeechOwnership()
        val owner = SpeechOwnership.Owner()
        gate.start(owner, "one") { gate.complete("one"); true }
        gate.stop(owner) { fail("already completed") }
    }

    @Test fun `delayed stop captured from A cannot stop newer B on same handle`() {
        val gate = SpeechOwnership()
        val owner = SpeechOwnership.Owner()
        var stops = 0
        gate.start(owner, "a") { true }
        val captured = requireNotNull(gate.currentId(owner))
        val queuedStop = { gate.cancel(owner, captured) { stops++ } }
        gate.start(owner, "b") { true }
        queuedStop()
        assertEquals(0, stops)
        assertEquals("b", gate.currentId(owner))
        gate.cancel(owner, "b") { stops++ }
        assertEquals(1, stops)
    }
}
