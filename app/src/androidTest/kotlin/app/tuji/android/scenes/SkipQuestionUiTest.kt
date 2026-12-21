package app.tuji.android.scenes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SkipQuestionUiTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun t(s: String) = LocalizedText(s, s, s)
    @Test fun skipShowsSafetyBeforeContinuingWithoutAnswerAndResetsOnNext() = runFlow(false)
    @Test fun skipSafetyRemainsReachableWithLargeTextAndUnsavedProgress() = runFlow(true)

    private fun runFlow(smallAndUnsaved: Boolean) {
        fun q(id: String, safety: LocalizedText?) = SceneQuestion(SceneQuestionId(id), SceneQuestion.Kind.Listening, t("Context"),
            listOf(Phrasing(PhrasingId("$id.p1"), Phrasing.Role.First, Phrasing.Speaker.Staff, Phrasing.Speed.Normal, false, SpokenLine("Line", "test", "unused.mp3"), null)),
            listOf(SceneChoice("a", t("Secret correct answer"), true), SceneChoice("b", t("Wrong"), false)), SceneResponse("Secret response", null), t("Secret explanation"), emptyList(), safetyAfterAttempt = safety)
        val scene = PracticeScene(4, SceneId("skip-ui"), 1, Destination.AUSTRALIA, SceneAudiences(SceneAudience.Student), SceneAccess.Free,
            t("Title"), t("Summary"), listOf(q("skip-ui.q1", t("Safety guidance")), q("skip-ui.q2", null)))
        val directory = File(context.cacheDir, "skip-ui-${System.nanoTime()}")
        val store = SceneProgressStore(directory).apply { use("fixture") }
        val session = ScenePracticeSession(scene, store)
        if (smallAndUnsaved) {
            val file = directory.resolve("fixture.json")
            check(file.delete())
            check(file.mkdir()) // Saving now fails; the question remains owed in memory.
        }
        val scenes = Scenes(context, lazy { error("no audio") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(context.cacheDir, "skip-ui-pkg-${System.nanoTime()}"))
        val audio = scenes.audio(null)
        rule.setContent { TujiTheme {
            val phase by session.phase.collectAsState()
            val saveStatus by store.saveStatus.collectAsState()
            val now = phase as? ScenePracticeSession.Phase.Practising
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides if (smallAndUnsaved) Density(density.density, 2f) else density) {
                Box(if (smallAndUnsaved) Modifier.size(320.dp, 240.dp) else Modifier) {
                    if (now != null) Column {
                        SceneSaveWarning(saveStatus) { store.retrySave("fixture", store.ownerVersion.value) }
                        session.safetyAfterAttempt?.let { SafetyAfterAttemptBanner(it.resolved(UiLanguage.En)) }
                        key(now.step) {
                            val step = session.steps[now.step]; val question = scene.questions[step.questionIndex]
                            StagedQuestion(scenes, audio, session, scene, now.step, step, question, null, now.question,
                                route = null, entered = true, language = UiLanguage.En, related = emptyList(), onOpenWord = {}, playLine = { _, _, _ -> }, onEnter = {})
                        }
                    }
                }
            }
        } }
        rule.onNodeWithTag("scene-safety-guidance").assertDoesNotExist()
        rule.onNodeWithTag("scene-skip-question").performScrollTo().performClick()
        rule.onNodeWithTag("scene-safety-guidance").assertIsDisplayed()
        rule.onNodeWithText("Safety guidance").assertExists()
        if (smallAndUnsaved) rule.onNodeWithTag("scene-save-warning").assertIsDisplayed()
        rule.onNodeWithText("Secret correct answer").assertDoesNotExist()
        rule.onNodeWithText("Secret response").assertDoesNotExist()
        rule.onNodeWithText("Secret explanation").assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.scene_next)).performScrollTo().performClick()
        rule.onNodeWithTag("scene-safety-guidance").assertDoesNotExist()
        rule.runOnIdle { assertEquals(SceneQuestionId("skip-ui.q2"), session.currentQuestion?.id); assertEquals(QuestionStage.New, store.book.value.progress(SceneQuestionId("skip-ui.q1")).stage) }
        directory.deleteRecursively()
    }
}
