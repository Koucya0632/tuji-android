package app.tuji.android.core.scenes

import app.tuji.android.core.scenes.ScenePracticeSession.QuestionPhase

/**
 * What a staged 問句 is showing. The photo, what lies on the counter and the
 * black box all read this one value, so they change together.
 */
sealed interface StageMoment {
    /** Before anything plays: what the traveller is here to do. */
    data object Door : StageMoment

    /** A line plays, with nothing to answer by until it ends. `again` after a first miss. */
    data class Listening(val again: Boolean) : StageMoment

    /** The traveller's turn. */
    data object Acting : StageMoment

    /** Their turn once more, after a second miss gave away what was said. */
    data object Told : StageMoment

    /** They did what the trip wanted, and this follows. */
    data object Happening : StageMoment

    /** What was said, to read, hear again and say. */
    data object Paper : StageMoment

    companion object {
        /**
         * `isWaiting`: the line has not been heard to its end. `isSettled`:
         * what followed has been on show long enough.
         */
        fun of(
            entered: Boolean,
            phase: QuestionPhase,
            kind: SceneQuestion.Kind,
            isWaiting: Boolean,
            isSettled: Boolean,
        ): StageMoment = when {
            !entered -> Door
            phase is QuestionPhase.Revealed -> if (isSettled) Paper else Happening
            // Only a line can be given away: a machine says nothing to explain.
            phase is QuestionPhase.AnsweredWrong && kind == SceneQuestion.Kind.Listening && phase.tried.size > 1 -> Told
            isWaiting -> Listening(again = phase is QuestionPhase.AnsweredWrong)
            else -> Acting
        }
    }
}
