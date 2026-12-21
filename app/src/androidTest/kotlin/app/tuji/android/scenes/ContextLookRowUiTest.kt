package app.tuji.android.scenes

import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import java.io.File
import org.junit.Rule
import org.junit.Test

class ContextLookRowUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun spokenLineAndInertIllustrationBothAppear() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun text(value: String) = LocalizedText(value, value, value)
        val screen = ScreenMock("Signed in", buttons = listOf(
            ScreenMock.Button("a", "Clock in"), ScreenMock.Button("b", "Roster"), ScreenMock.Button("c", "Help"),
        ), interaction = ScreenMock.Interaction.ContextOnly)
        val line = SpokenLine("Tap Clock in on the app", "voice", "p1.mp3")
        val phrase = Phrasing(PhrasingId("look.q1.p1"), Phrasing.Role.First, Phrasing.Speaker.Manager,
            Phrasing.Speed.Normal, false, line, screen)
        val question = SceneQuestion(SceneQuestionId("look.q1"), SceneQuestion.Kind.Listening, text("context"),
            listOf(phrase), listOf(SceneChoice("a", text("Clock in choice"), true),
                SceneChoice("b", text("Roster choice"), false), SceneChoice("c", text("Help choice"), false)),
            SceneResponse("Done", null), text("explanation"), emptyList())
        val scene = PracticeScene(4, SceneId("look"), 1, Destination.AUSTRALIA,
            SceneAudiences(SceneAudience.Student), SceneAccess.Free, text("title"), text("summary"), listOf(question))
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false },
            File(context.cacheDir, "look-context-${System.nanoTime()}"))
        val audio = scenes.audio(null)
        rule.setContent { TujiTheme {
            LookRow(audio, scene, question, 1, UiLanguage.ZhHant, emptyList(), {}, playable = false, onPick = {})
        } }
        rule.onNodeWithText("Tap Clock in on the app").assertExists()
        rule.onNodeWithText("Signed in").assertExists().assertHasNoClickAction()
        rule.onNodeWithText(context.getString(app.tuji.android.R.string.scene_context_example_selected, "Clock in"))
            .assertExists().assertHasNoClickAction()
        rule.onNodeWithText("Roster").assertExists().assertHasNoClickAction()
        rule.onNodeWithText("Help").assertExists().assertHasNoClickAction()
    }
}
