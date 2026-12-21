package app.tuji.android.scenes

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ContextLookRowUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun contextQuestionIsNeutralRegardlessOfProgress() {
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
        val store = SceneProgressStore(File(context.cacheDir, "look-progress-${System.nanoTime()}"))
        store.use("fixture")
        fun showRow(q: SceneQuestion) {
            rule.setContent { TujiTheme {
                LookRow(audio, scene, q, 1, UiLanguage.ZhHant, emptyList(), {}, playable = true, onPick = {})
            } }
        }
        showRow(question)
        fun assertNeutral() {
            rule.onNodeWithText(context.getString(app.tuji.android.R.string.scene_context_hidden)).assertExists()
            for (secret in listOf("Tap Clock in on the app", "Signed in", "Clock in choice", "Done", "Roster", "Help")) {
                rule.onNodeWithText(secret).assertDoesNotExist()
            }
        }
        assertNeutral() // Before starting practice.
        val session = ScenePracticeSession(scene, store)
        rule.runOnIdle {
            session.answer(session.currentAttempt, "b")
            assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.AnsweredWrong)
        }
        assertNeutral() // An actual wrong answer does not unlock the detail page.
        rule.runOnIdle {
            session.answer(session.currentAttempt, "a")
            session.next(session.currentAttempt)
            assertTrue(session.phase.value is ScenePracticeSession.Phase.Finished)
        }
        assertNeutral() // Completion still has no version-bound correct evidence.
    }

    @Test fun legacyLookRowStillShowsItsLineAndResponse() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun text(value: String) = LocalizedText(value, value, value)
        val line = SpokenLine("Legacy spoken line", "voice", "p1.mp3")
        val phrase = Phrasing(PhrasingId("legacy.q1.p1"), Phrasing.Role.First, Phrasing.Speaker.Staff,
            Phrasing.Speed.Normal, false, line, null)
        val question = SceneQuestion(SceneQuestionId("legacy.q1"), SceneQuestion.Kind.Listening, text("context"),
            listOf(phrase), listOf(SceneChoice("a", text("Legacy meaning"), true)),
            SceneResponse("Legacy response", null), text("explanation"), emptyList())
        val scene = PracticeScene(3, SceneId("legacy"), 1, Destination.AUSTRALIA,
            SceneAudiences(SceneAudience.Student), SceneAccess.Free, text("title"), text("summary"), listOf(question))
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false },
            File(context.cacheDir, "look-legacy-${System.nanoTime()}"))
        rule.setContent { TujiTheme {
            LookRow(scenes.audio(null), scene, question, 1, UiLanguage.ZhHant, emptyList(), {}, playable = false, onPick = {})
        } }
        rule.onNodeWithText("Legacy spoken line").assertExists()
        rule.onNodeWithText("Legacy response").assertExists()
    }
}
