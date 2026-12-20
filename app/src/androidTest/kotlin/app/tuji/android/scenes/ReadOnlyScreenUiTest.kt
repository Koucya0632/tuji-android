package app.tuji.android.scenes

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import app.tuji.android.R
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ReadOnlyScreenUiTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun t(h: String, s: String = h) = LocalizedText(h, s, "context")
    private fun runCase(language: UiLanguage, review: Boolean, lastReview: Boolean = false) {
        fun question(id: String): SceneQuestion {
            fun phrase(n: Int, order: List<String>) = Phrasing(PhrasingId("$id.p$n"), if (n == 1) Phrasing.Role.First else Phrasing.Role.Review,
                Phrasing.Speaker.Screen, Phrasing.Speed.Normal, false, null,
                ScreenMock(if (n == 1) "Tap on" else if (n == 2) "Tap card" else "Tap to enter", null, emptyList(), ScreenMock.Interaction.ReadOnly, order))
            return SceneQuestion(SceneQuestionId(id), SceneQuestion.Kind.Screen, t("GOAL SECRET"),
                listOf(phrase(1,listOf("a","c","b")), phrase(2,listOf("b","a","c")), phrase(3,listOf("c","b","a"))),
                listOf(SceneChoice("a",t("感應卡","感应卡"),true),SceneChoice("b",t("現金","现金"),false),SceneChoice("c",t("取消"),false)),
                SceneResponse("Done",null),t("後續解說","后续解说"),emptyList(), safetyAfterAttempt=t("安全提示","安全提示"))
        }
        val scene = PracticeScene(4, SceneId("screen-ui"), 1, Destination.AUSTRALIA, SceneAudiences(SceneAudience.Student), SceneAccess.Free,
            t("Title"),t("Summary"),listOf(question("screen-ui.q1"), question("screen-ui.q2")))
        val store = SceneProgressStore(File(context.cacheDir, "readonly-ui-${System.nanoTime()}")).apply { use("fixture") }
        if (review) store.update { book -> book.copy(questions = scene.questions.associate { q -> q.id to QuestionProgress(QuestionStage.AwaitingReview(LocalDay.of(2020,1,1)), if (lastReview) setOf(PhrasingId("${q.id.raw}.p2")) else emptySet(), if (lastReview) 1 else 0) }) }
        val session = ScenePracticeSession(scene, store)
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(context.cacheDir, "readonly-pkg-${System.nanoTime()}"))
        val audio = scenes.audio(null)
        rule.setContent { TujiTheme {
            val phase by session.phase.collectAsState()
            val now = phase as? ScenePracticeSession.Phase.Practising
            if (now != null) Column {
                session.safetyAfterAttempt?.let { SafetyAfterAttemptBanner(it.resolved(language)) }
                key(now.step) {
                    val step = session.steps[now.step]; val q = scene.questions[step.questionIndex]
                    StagedQuestion(scenes,audio,session,scene,now.step,step,q,null,now.question,route=null,entered=true,language=language,
                        related=emptyList(),onOpenWord={},playLine={_,_,_-> error("no audio expected") },onEnter={})
                }
            }
        } }
        val a=if(language==UiLanguage.ZhHant) "感應卡" else "感应卡"
        val b=if(language==UiLanguage.ZhHant) "現金" else "现金"
        rule.onNodeWithText(if(lastReview) "Tap to enter" else if(review) "Tap card" else "Tap on").assertIsDisplayed()
        rule.onNodeWithTag("scene-skip-question").assertDoesNotExist()
        rule.onNodeWithText("GOAL SECRET").assertDoesNotExist()
        rule.onNodeWithText(a).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        val ay=rule.onNodeWithText(a).fetchSemanticsNode().boundsInRoot.top
        val by=rule.onNodeWithText(b).fetchSemanticsNode().boundsInRoot.top
        val cy=rule.onNodeWithText("取消").fetchSemanticsNode().boundsInRoot.top
        if(lastReview) assertTrue(cy < by && by < ay) else if(review) assertTrue(by < ay && ay < cy) else assertTrue(ay < cy && cy < by)
        rule.onNodeWithText(b).performScrollTo().performClick()
        rule.onNodeWithTag("scene-safety-guidance").assertIsDisplayed()
        rule.onNodeWithText("GOAL SECRET").assertDoesNotExist()
        rule.onNodeWithText(b).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, context.getString(R.string.scene_choice_incorrect_state)))
        rule.onNodeWithText(a).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)).performScrollTo().performClick()
        rule.runOnIdle { assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.Revealed) }
        rule.onNodeWithText(a).performScrollTo().assertIsDisplayed().assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, context.getString(R.string.scene_choice_correct_state)))
        rule.onNodeWithText(b).assertDoesNotExist()
        rule.onNodeWithText("取消").assertDoesNotExist()
        rule.runOnIdle { session.next(session.currentAttempt) }
        rule.onNodeWithTag("scene-safety-guidance").assertDoesNotExist()
        rule.onNodeWithText("GOAL SECRET").assertDoesNotExist()
        rule.runOnIdle { assertEquals(SceneQuestionId("screen-ui.q2"), session.currentQuestion?.id) }
    }
    @Test fun firstTraditional() = runCase(UiLanguage.ZhHant,false)
    @Test fun firstSimplified() = runCase(UiLanguage.ZhHans,false)
    @Test fun reviewTraditional() = runCase(UiLanguage.ZhHant,true)
    @Test fun reviewSimplified() = runCase(UiLanguage.ZhHans,true)
    @Test fun finalReviewTraditional() = runCase(UiLanguage.ZhHant,true,lastReview=true)
}
