package app.tuji.android.core.scenes

import app.tuji.android.core.scenes.ScenePracticeSession.QuestionPhase
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a staged 問句 shows, from the door to the paper. */
class StageMomentTest {
    private fun moment(
        phase: QuestionPhase,
        entered: Boolean = true,
        kind: SceneQuestion.Kind = SceneQuestion.Kind.Listening,
        isWaiting: Boolean = false,
        isSettled: Boolean = false,
    ) = StageMoment.of(entered, phase, kind, isWaiting, isSettled)

    private fun missed(vararg tried: String) = QuestionPhase.AnsweredWrong(tried.toSet())

    @Test fun `nothing is asked before the traveller walks in`() =
        assertEquals(StageMoment.Door, moment(QuestionPhase.Presenting, entered = false, isWaiting = true))

    @Test fun `the replies wait for the line to end`() {
        assertEquals(StageMoment.Listening(again = false), moment(QuestionPhase.Presenting, isWaiting = true))
        assertEquals(StageMoment.Acting, moment(QuestionPhase.Presenting))
    }

    @Test fun `a first miss only plays the line again`() {
        assertEquals(StageMoment.Listening(again = true), moment(missed("a"), isWaiting = true))
        assertEquals(StageMoment.Acting, moment(missed("a")))
    }

    @Test fun `a second miss gives the line away at once`() =
        assertEquals(StageMoment.Told, moment(missed("a", "b"), isWaiting = true))

    @Test fun `a machine is never explained however often it is missed`() =
        assertEquals(StageMoment.Acting, moment(missed("a", "b", "c"), kind = SceneQuestion.Kind.Screen))

    @Test fun `what follows is shown before the paper`() {
        assertEquals(StageMoment.Happening, moment(QuestionPhase.Revealed(firstTry = true)))
        assertEquals(StageMoment.Paper, moment(QuestionPhase.Revealed(firstTry = false), isSettled = true))
    }
}
