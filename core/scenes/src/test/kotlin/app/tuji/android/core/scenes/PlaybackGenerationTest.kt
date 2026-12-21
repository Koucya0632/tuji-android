package app.tuji.android.core.scenes

import org.junit.Assert.*
import org.junit.Test

class PlaybackGenerationTest {
    @Test fun `late completion and cleanup cannot end replacement`() {
        val gate = PlaybackGeneration<Any>()
        val a = Any()
        val b = Any()
        val old = gate.begin(a)
        val queuedCleanup = { gate.end(old) }
        val current = gate.begin(b)
        assertFalse(queuedCleanup())
        assertTrue(gate.isCurrent(current))
        assertTrue(gate.end(current))
        val replay = gate.begin(a)
        assertFalse(gate.end(old))
        assertTrue(gate.isCurrent(replay))
    }

    @Test fun `queued attempt after account switch cannot submit fallback`() {
        val lease = AttemptLease()
        val queue = mutableListOf<() -> Unit>()
        var started = 0
        queue += { lease.ifValid { started++ } }
        lease.invalidate()
        queue.removeAt(0)()
        assertEquals(0, started)
        val replacement = AttemptLease()
        queue += { replacement.ifValid { started++ } }
        queue.removeAt(0)()
        assertEquals(1, started)
    }
}
