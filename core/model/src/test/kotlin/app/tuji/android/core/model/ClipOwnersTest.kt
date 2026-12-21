package app.tuji.android.core.model

import org.junit.Assert.*
import org.junit.Test

class ClipOwnersTest {
    @Test fun `delayed stop cannot remove newer request on same handle`() {
        val turns = AudioTurn()
        val owners = ClipOwners()
        val owner = SpeechOwnership.Owner()
        val a = turns.claim()
        owners.begin(owner, a)
        owners.setId(owner, a, "a")
        val old = requireNotNull(owners.capture(owner))
        val b = turns.claim()
        owners.begin(owner, b)
        owners.setId(owner, b, "b")
        assertNull(owners.take(owner, old))
        assertEquals("b", owners.capture(owner)?.id)
        assertEquals("b", owners.take(owner, requireNotNull(owners.capture(owner)))?.id)
    }

    @Test fun `stop captured before id assignment still stops that request`() {
        val turns = AudioTurn()
        val owners = ClipOwners()
        val owner = SpeechOwnership.Owner()
        val ticket = turns.claim()
        owners.begin(owner, ticket)
        val old = requireNotNull(owners.capture(owner))
        owners.setId(owner, ticket, "a")
        assertEquals("a", owners.take(owner, old)?.id)
    }
}
