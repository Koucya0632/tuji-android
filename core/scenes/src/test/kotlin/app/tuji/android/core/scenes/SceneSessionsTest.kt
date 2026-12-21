package app.tuji.android.core.scenes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SceneSessionsTest {
    @get:Rule val temp = TemporaryFolder()

    private fun bank(revision: Int, questions: Int) =
        SceneFixture.scene(SceneFixture.sceneJson("bank", revision = revision, clips = (0 until questions).map { "bank.q$it.p1.mp3" })).copy(stage = null)

    private fun sessions() = SceneSessions(SceneProgressStore(temp.root).apply { use("acct") })

    @Test fun `playback lease revoked by next and direct owner switches`() {
        val store = SceneProgressStore(temp.root).apply { use("a") }
        val session = ScenePracticeSession(bank(1, 3), store)
        val first = session.currentAttempt
        val firstLease = requireNotNull(session.playbackLease(first))
        var cancelled = 0
        firstLease.onInvalidated { cancelled++ }
        assertEquals("ok", firstLease.ifValid { "ok" })
        session.answer(first, "a")
        session.next(first)
        assertEquals(1, cancelled)
        assertEquals(null, firstLease.ifValid { "stale" })
        val second = requireNotNull(session.playbackLease(session.currentAttempt))
        second.onInvalidated { cancelled++ }
        store.use("b")
        store.use("a")
        assertEquals(2, cancelled)
        assertEquals(null, second.ifValid { "stale" })
        val replacement = ScenePracticeSession(bank(1, 3), store)
        assertEquals("new", requireNotNull(replacement.playbackLease(replacement.currentAttempt)).ifValid { "new" })
    }

    @Test fun `detail lease cannot revive after A B A and versions always change`() {
        val store = SceneProgressStore(temp.root).apply { use("a") }
        val first = store.leaseForOwner("a")
        val version = store.ownerVersion.value
        store.use("b")
        val second = store.leaseForOwner("b")
        assertEquals(null, first.ifValid { "old" })
        assertEquals(null, store.leaseForOwner("a").ifValid { "wrong account" })
        store.use("a")
        assertTrue(store.ownerVersion.value > version)
        assertEquals(null, first.ifValid { "revived" })
        assertEquals(null, second.ifValid { "old b" })
        assertEquals("current", store.leaseForOwner("a").ifValid { "current" })
    }

    @Test fun `guarded creation rejects stale owner epochs even after returning to same account`() {
        val store = SceneProgressStore(temp.root)
        val sessions = SceneSessions(store)
        sessions.switchOwner("a")
        val oldEpoch = store.currentEpoch()
        sessions.switchOwner("b")
        sessions.switchOwner("a")
        assertEquals(null, sessions.sessionIfReadable(bank(1, 1), null, "a", oldEpoch))
        assertEquals(null, sessions.sessionIfReadable(bank(1, 1), null, "b", store.currentEpoch()))
        assertTrue(sessions.sessionIfReadable(bank(1, 1), null, "a", store.currentEpoch()) != null)
    }

    @Test fun `a pass keeps its version until it is finished`() {
        val sessions = sessions()
        val pass = sessions.session(bank(1, questions = 3), null)
        pass.answer(pass.currentAttempt, "a")
        pass.next(pass.currentAttempt)
        // A shorter version arrived while a word page was open.
        val back = sessions.session(bank(2, questions = 2), null)
        assertSame(pass, back)
        assertEquals(1, back.scene.revision)
        assertEquals(3, back.steps.size)
        repeat(2) {
            back.answer(back.currentAttempt, "a")
            back.next(back.currentAttempt)
        }
        assertTrue(back.phase.value is ScenePracticeSession.Phase.Finished)
        val next = sessions.session(bank(2, questions = 2), null)
        assertNotSame(pass, next)
        assertEquals(2, next.scene.revision)
    }

    @Test fun `owner epochs reject stale callbacks across A B A and old close`() {
        val store = SceneProgressStore(temp.root)
        val sessions = SceneSessions(store)
        sessions.switchOwner("a")
        val a = sessions.session(bank(1, 3), null)
        val oldA = a.currentAttempt
        sessions.switchOwner("b")
        val b = sessions.session(bank(1, 3), null)
        val bSnapshot = store.book.value
        a.answer(oldA, "a")
        org.junit.Assert.assertFalse(sessions.end(a))
        assertEquals(bSnapshot, store.book.value)
        assertSame(b, sessions.session(bank(1, 3), null))
        sessions.switchOwner("a")
        val a2 = sessions.session(bank(1, 3), null)
        val before = store.book.value
        a.answer(oldA, "a")
        b.answer(b.currentAttempt, "a")
        org.junit.Assert.assertFalse(sessions.end(b))
        assertEquals(before, store.book.value)
        assertSame(a2, sessions.session(bank(1, 3), null))
        a2.answer(a2.currentAttempt, "a")
        assertTrue((a2.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.Revealed)
    }

    @Test fun `store epoch blocks stale session even after direct A B A owner changes`() {
        val store = SceneProgressStore(temp.root).apply { use("a") }
        val old = ScenePracticeSession(bank(1, 3), store)
        val token = old.currentAttempt
        store.use("b")
        val b = store.book.value
        old.answer(token, "a")
        assertEquals(b, store.book.value)
        store.use("a")
        val a = store.book.value
        old.answer(token, "a")
        assertEquals(a, store.book.value)
        assertEquals(ScenePracticeSession.QuestionPhase.Presenting, (old.phase.value as ScenePracticeSession.Phase.Practising).question)
    }

    @Test fun `owner epoch rejects stale next hint and replay with no state or progress changes`() {
        val store = SceneProgressStore(temp.root).apply { use("a") }
        val old = ScenePracticeSession(bank(1, 3), store)
        val token = old.currentAttempt
        // A second session remains presenting so hint mutation can be observed separately.
        val presenting = ScenePracticeSession(bank(1, 3), store)
        old.answer(token, "a")
        val oldPhase = old.phase.value
        val presentingPhase = presenting.phase.value
        val field = ScenePracticeSession::class.java.getDeclaredField("hinted").apply { isAccessible = true }
        fun hinted() = (field.get(presenting) as Set<*>).toSet()
        val originalHints = hinted()
        store.use("b")
        val b = store.book.value
        old.next(old.currentAttempt); presenting.noteHint(presenting.currentAttempt)
        assertEquals(null, presenting.askAgain(presenting.currentAttempt))
        assertEquals(oldPhase, old.phase.value); assertEquals(presentingPhase, presenting.phase.value)
        assertEquals(originalHints, hinted()); assertEquals(b, store.book.value)
        store.use("a")
        val aBook = store.book.value
        old.next(old.currentAttempt); presenting.noteHint(presenting.currentAttempt)
        assertEquals(null, presenting.askAgain(presenting.currentAttempt))
        assertEquals(oldPhase, old.phase.value); assertEquals(presentingPhase, presenting.phase.value)
        assertEquals(originalHints, hinted()); assertEquals(aBook, store.book.value)
    }

    @Test fun `ending a pass or taking another trip starts over`() {
        val store = SceneProgressStore(temp.root).apply { use("acct") }
        val sessions = SceneSessions(store)
        val pass = sessions.session(bank(1, questions = 3), null)
        val stale = pass.currentAttempt
        val replacement = sessions.session(bank(1, questions = 3), "other")
        assertNotSame(pass, replacement)
        val phase = replacement.phase.value
        val progress = store.book.value
        pass.answer(stale, "a")
        assertEquals(phase, replacement.phase.value)
        assertEquals(progress, store.book.value)
        assertEquals(ScenePracticeSession.QuestionPhase.Presenting, (pass.phase.value as ScenePracticeSession.Phase.Practising).question)
        val other = sessions.session(bank(1, questions = 3), "other")
        sessions.end(other)
        assertNotSame(other, sessions.session(bank(1, questions = 3), "other"))
    }
}
