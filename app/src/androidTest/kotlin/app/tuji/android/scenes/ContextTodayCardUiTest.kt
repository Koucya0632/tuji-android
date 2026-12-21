package app.tuji.android.scenes

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import org.junit.Rule
import org.junit.Test

class ContextTodayCardUiTest {
    @get:Rule val rule = createComposeRule()
    private fun scene(context: Boolean): PracticeScene {
        fun t(value: String) = LocalizedText(value, value, value)
        val screen = if (context) ScreenMock("Signed in", buttons = listOf(ScreenMock.Button("a", "Clock in")),
            interaction = ScreenMock.Interaction.ContextOnly) else null
        val phrase = Phrasing(PhrasingId("today.q.p1"), Phrasing.Role.First, Phrasing.Speaker.Staff,
            Phrasing.Speed.Normal, false, SpokenLine("Tap Clock in", "voice", "p1.mp3"), screen)
        val question = SceneQuestion(SceneQuestionId("today.q"), SceneQuestion.Kind.Listening, t("context"),
            listOf(phrase), listOf(SceneChoice("a", t("clock in"), true)), SceneResponse("done", null), t("explanation"), emptyList())
        return PracticeScene(if (context) 4 else 3, SceneId("today"), 1, Destination.AUSTRALIA,
            SceneAudiences(SceneAudience.Student), SceneAccess.Free, t("Scene title"), t("summary"), listOf(question))
    }
    @Test fun contextQuestionNeverExposesSpokenLineOnActualCard() {
        val scene = scene(true)
        rule.setContent { TujiTheme { SceneTodayCardContent(SceneCardPick(scene, SceneCardPick.State.NotStarted, listOf(false)),
            SceneProgressBook(), UiLanguage.ZhHant, {}, {}) } }
        rule.onNodeWithText("Scene title").assertExists()
        rule.onNodeWithText("「Tap Clock in」").assertDoesNotExist()
    }
    @Test fun legacyQuestionStillShowsSpokenLineOnActualCard() {
        val scene = scene(false)
        rule.setContent { TujiTheme { SceneTodayCardContent(SceneCardPick(scene, SceneCardPick.State.NotStarted, listOf(false)),
            SceneProgressBook(), UiLanguage.ZhHant, {}, {}) } }
        rule.onNodeWithText("「Tap Clock in」").assertExists()
    }
}
