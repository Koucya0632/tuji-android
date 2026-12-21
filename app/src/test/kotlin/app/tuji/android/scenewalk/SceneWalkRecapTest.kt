package app.tuji.android.scenewalk

import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.SceneWalkRecap
import app.tuji.android.core.model.TopicChatOffer
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneAccess
import app.tuji.android.core.scenes.SceneAudience
import app.tuji.android.core.scenes.SceneAudiences
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SceneQuestionId
import app.tuji.android.core.scenes.SceneResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 走一遍's recap: which 問句 came up, in the order the server lists them. Decisions, not sentences. */
class SceneWalkRecapTest {

    @Test fun `recap hides protected goals regardless of server status`() {
        val q = question("protected", SceneQuestion.Kind.Listening).copy(wordReveal = SceneQuestion.WordReveal.AfterResolution)
        assertEquals(null, recapGoal(q, UiLanguage.ZhHant))
        assertEquals("g", recapGoal(q.copy(wordReveal = null), UiLanguage.ZhHant))
        val screen = q.copy(kind = SceneQuestion.Kind.Screen)
        assertEquals(null, recapGoal(screen, UiLanguage.En))
    }

    @Test fun `context screen hides recap goal while old question remains visible`() {
        val screen = app.tuji.android.core.scenes.ScreenMock("heading", buttons = emptyList(),
            interaction = app.tuji.android.core.scenes.ScreenMock.Interaction.ContextOnly)
        val p = app.tuji.android.core.scenes.Phrasing(app.tuji.android.core.scenes.PhrasingId("p"),
            app.tuji.android.core.scenes.Phrasing.Role.First, app.tuji.android.core.scenes.Phrasing.Speaker.Staff,
            app.tuji.android.core.scenes.Phrasing.Speed.Normal, false, null, screen)
        val q = question("context", SceneQuestion.Kind.Listening).copy(phrasings = listOf(p))
        assertEquals(null, recapGoal(q, UiLanguage.ZhHant))
        assertEquals("g", recapGoal(q.copy(phrasings = listOf(p.copy(screen = null))), UiLanguage.ZhHant))
    }

    private val text = LocalizedText("g", "g", "g")

    private fun question(id: String, kind: SceneQuestion.Kind) = SceneQuestion(
        id = SceneQuestionId(id),
        kind = kind,
        goal = text,
        phrasings = emptyList(),
        choices = emptyList(),
        response = SceneResponse("はい", null),
        explanation = text,
        wordIds = emptyList(),
    )

    private val scene = PracticeScene(
        schemaVersion = 3,
        id = SceneId("konbini"),
        revision = 1,
        destination = Destination.JAPAN,
        audience = SceneAudiences(SceneAudience.Travel),
        access = SceneAccess.Free,
        title = text,
        summary = text,
        questions = listOf(
            question("a", SceneQuestion.Kind.Listening),
            question("b", SceneQuestion.Kind.Listening),
            question("c", SceneQuestion.Kind.Listening),
            question("s1", SceneQuestion.Kind.Screen),
            question("s2", SceneQuestion.Kind.Screen),
        ),
    )

    private fun q(id: String) = scene.questions.first { it.id.raw == id }

    private fun heard(id: String, asked: Boolean, understood: Boolean) = SceneWalkRecap.Listening(id, asked, understood)

    @Test fun `listening rows follow the recap order and say what happened`() {
        val recap = SceneWalkRecap(
            listening = listOf(heard("c", true, true), heard("a", true, false), heard("b", false, false)),
        )
        assertEquals(
            listOf(
                SceneWalkRecapRow.Understood(q("c")),
                SceneWalkRecapRow.Missed(q("a")),
                SceneWalkRecapRow.NotAsked(q("b")),
            ),
            recapRows(recap, scene).first,
        )
    }

    @Test fun `a question the app does not know is skipped`() {
        val recap = SceneWalkRecap(
            listening = listOf(heard("a", true, true), heard("newer-than-the-app", true, true), heard("b", true, false)),
            screen = listOf(SceneWalkRecap.Screen("gone", true)),
        )
        val (listening, screen) = recapRows(recap, scene)
        assertEquals(listOf(SceneWalkRecapRow.Understood(q("a")), SceneWalkRecapRow.Missed(q("b"))), listening)
        assertTrue(screen.isEmpty())
    }

    @Test fun `screen questions only appear under screen`() {
        val recap = SceneWalkRecap(
            listening = listOf(heard("a", true, true)),
            screen = listOf(SceneWalkRecap.Screen("s1", true), SceneWalkRecap.Screen("s2", false)),
        )
        val (listening, screen) = recapRows(recap, scene)
        assertEquals(listOf(SceneWalkRecapRow.Understood(q("a"))), listening)
        assertEquals(listOf("s1", "s2"), screen.map { it.first.id.raw })
        assertEquals(listOf(true, false), screen.map { it.second })
    }

    @Test fun `a screen question listed as listening is not shown there`() {
        val recap = SceneWalkRecap(listening = listOf(heard("s1", true, true)))
        assertTrue(recapRows(recap, scene).first.isEmpty())
    }

    @Test fun `a listening question listed as screen is not shown there`() {
        val recap = SceneWalkRecap(screen = listOf(SceneWalkRecap.Screen("a", true)))
        assertTrue(recapRows(recap, scene).second.isEmpty())
    }

    @Test fun `a walk again needs points for one more reply`() {
        assertTrue(SceneWalkOffer.coversAReply(TopicChatOffer(minPoints = 1, maxPoints = 5, available = 5)))
        assertFalse(SceneWalkOffer.coversAReply(TopicChatOffer(minPoints = 1, maxPoints = 5, available = 4)))
    }
}
