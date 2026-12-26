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
        SceneFixture.scene(SceneFixture.sceneJson("bank", revision = revision, clips = (0 until questions).map { "bank.q$it.p1.mp3" }))

    private fun sessions() = SceneSessions(SceneProgressStore(temp.root).apply { use("acct") })

    @Test fun `a pass keeps its version until it is finished`() {
        val sessions = sessions()
        val pass = sessions.session(bank(1, questions = 3), null)
        pass.answer("a")
        pass.next()
        // A shorter version arrived while a word page was open.
        val back = sessions.session(bank(2, questions = 2), null)
        assertSame(pass, back)
        assertEquals(1, back.scene.revision)
        assertEquals(3, back.steps.size)
        repeat(2) {
            back.answer("a")
            back.next()
        }
        assertTrue(back.phase.value is ScenePracticeSession.Phase.Finished)
        val next = sessions.session(bank(2, questions = 2), null)
        assertNotSame(pass, next)
        assertEquals(2, next.scene.revision)
    }

    @Test fun `ending a pass or taking another trip starts over`() {
        val sessions = sessions()
        val pass = sessions.session(bank(1, questions = 3), null)
        assertNotSame(pass, sessions.session(bank(1, questions = 3), "other"))
        val other = sessions.session(bank(1, questions = 3), "other")
        sessions.end()
        assertNotSame(other, sessions.session(bank(1, questions = 3), "other"))
    }

    @Test fun `going over the missed ones is the pass on screen`() {
        val sessions = sessions()
        val pass = sessions.session(bank(1, questions = 2), null)
        pass.answer("b")
        repeat(2) {
            pass.answer("a")
            pass.next()
        }
        val retry = sessions.retry((pass.phase.value as ScenePracticeSession.Phase.Finished).summary)
        assertEquals(1, retry?.steps?.size)
        // Back from a word page.
        assertSame(retry, sessions.session(bank(2, questions = 2), null))
    }

    private val reported = mutableListOf<Pair<String, ScenePracticeSession.Milestone>>()

    private fun reporting() = SceneSessions(SceneProgressStore(temp.root).apply { use("acct") }) { id, milestone -> reported += id.raw to milestone }

    @Test fun `a pass reports its start once, then its end`() {
        val sessions = reporting()
        val pass = sessions.session(bank(1, questions = 2), null)
        // Back from a word page: the same pass, not another start.
        sessions.session(bank(1, questions = 2), null)
        assertEquals(listOf("bank" to ScenePracticeSession.Milestone.Started), reported)
        repeat(2) {
            pass.answer("a")
            pass.next()
        }
        assertEquals(
            listOf("bank" to ScenePracticeSession.Milestone.Started, "bank" to ScenePracticeSession.Milestone.Completed),
            reported,
        )
    }

    @Test fun `a pass left halfway reports only its start`() {
        val sessions = reporting()
        val pass = sessions.session(bank(1, questions = 2), null)
        pass.answer("a")
        pass.next()
        sessions.end()
        assertEquals(listOf("bank" to ScenePracticeSession.Milestone.Started), reported)
    }

    @Test fun `going over the missed ones reports nothing more`() {
        val sessions = reporting()
        val pass = sessions.session(bank(1, questions = 2), null)
        pass.answer("b")
        repeat(2) {
            pass.answer("a")
            pass.next()
        }
        val before = reported.toList()
        assertEquals(2, before.size)
        val retry = sessions.retry((pass.phase.value as ScenePracticeSession.Phase.Finished).summary)!!
        retry.answer("a")
        retry.next()
        assertTrue(retry.phase.value is ScenePracticeSession.Phase.Finished)
        assertEquals(before, reported)
    }
}
