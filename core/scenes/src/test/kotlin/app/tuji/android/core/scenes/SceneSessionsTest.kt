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
}
