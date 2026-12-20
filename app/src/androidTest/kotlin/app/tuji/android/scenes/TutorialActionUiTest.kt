package app.tuji.android.scenes

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Fixed content fixture; no scene assets, network or playback. */
class TutorialActionUiTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun fixture(): PracticeScene {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("au-tutorial-action-schema4.json").readBytes()
        assertEquals("8ea87f98dd950a44001d2a407c0132a8146ec451a7ce69e34c6fe02b602efc53", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val raw = bytes.toString(Charsets.UTF_8)
        val error = assertThrows(MissingFieldException::class.java) { SceneCatalog.decode(SceneId("au-tutorial")) { raw } }
        assertTrue(error.message.orEmpty().contains("wordIds"))
        val root = Json.parseToJsonElement(raw).jsonObject
        val questions = root.getValue("questions").jsonArray
        assertEquals(5, questions.count { "wordIds" !in it.jsonObject })
        val patched = JsonObject(root + ("questions" to JsonArray(questions.map { element ->
            val q = element.jsonObject
            if ("wordIds" in q) q else JsonObject(q + ("wordIds" to JsonArray(emptyList())))
        })))
        assertEquals(questions[2], patched.getValue("questions").jsonArray[2])
        return SceneCatalog.decode(SceneId("au-tutorial")) { patched.toString() }
    }
    private fun runFlow(language: UiLanguage, review: Boolean) {
        val scene = fixture()
        val store = SceneProgressStore(File(context.cacheDir, "tutorial-ui-${System.nanoTime()}"))
        store.use("fixture")
        if (review) store.update { book -> book.copy(questions = scene.questions.associate { q -> q.id to QuestionProgress(QuestionStage.AwaitingReview(LocalDay.of(2020, 1, 1))) }) }
        val session = ScenePracticeSession(scene, store)
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(context.cacheDir, "tutorial-ui-pack-${System.nanoTime()}"))
        val audio = scenes.audio(null)
        rule.setContent { TujiTheme {
            val phase by session.phase.collectAsState()
            val now = phase as? ScenePracticeSession.Phase.Practising
            if (now != null) key(now.step) {
                val step = session.steps[now.step]
                val q = scene.questions[step.questionIndex]
                StagedQuestion(scenes, audio, session, scene, now.step, step, q, scene.stageStep(q.id), now.question,
                    route = null, entered = true, language = language, related = emptyList(), onOpenWord = {}, playLine = { _, _, _ -> }, onEnter = {})
            }
        } }
        val actionLabel = context.getString(R.string.scene_action)
        val replyLabel = context.getString(R.string.scene_you_can_say)
        val playLabel = context.getString(R.string.scene_play_response)
        val expected = mapOf("01" to ("與另外兩人組隊" to "与另外两人组队"), "02" to ("看第 4 張" to "看第 4 张"), "03" to ("上傳至 student portal" to "上传至 student portal"), "05" to ("透過 portal 申請延期" to "通过 portal 申请延期"))
        assertEquals(6, session.steps.size)
        for (i in 0 until 6) {
            val q = requireNotNull(session.currentQuestion)
            assertEquals(if (review) PracticeMode.Review else PracticeMode.First, session.currentStep?.mode)
            val suffix = q.id.raw.takeLast(2)
            val actionText = expected[suffix]?.let { if (language == UiLanguage.ZhHant) it.first else it.second }
            rule.onNodeWithText(actionLabel).assertDoesNotExist()
            rule.onNodeWithText(replyLabel).assertDoesNotExist()
            rule.onNodeWithContentDescription(playLabel).assertDoesNotExist()
            val expectedResponse = actionText ?: if (suffix == "04") "Friday, five p.m." else "Here."
            val beforeCount = rule.onAllNodesWithText(expectedResponse).fetchSemanticsNodes().size
            val attempt = session.currentAttempt
            rule.runOnIdle { session.answer(attempt, q.choices.first { !it.correct }.id) }
            rule.onNodeWithText(actionLabel).assertDoesNotExist()
            rule.onNodeWithText(replyLabel).assertDoesNotExist()
            rule.onNodeWithContentDescription(playLabel).assertDoesNotExist()
            assertEquals(beforeCount, rule.onAllNodesWithText(expectedResponse).fetchSemanticsNodes().size)
            rule.runOnIdle { session.answer(attempt, requireNotNull(q.correctChoice).id) }
            if (actionText != null) {
                rule.onNodeWithText(actionLabel).performScrollTo().assertIsDisplayed()
                assertEquals(beforeCount + 1, rule.onAllNodesWithText(actionText).fetchSemanticsNodes().size)
                rule.onNodeWithContentDescription(playLabel).assertDoesNotExist()
            } else {
                rule.onNodeWithText(replyLabel).performScrollTo().assertIsDisplayed()
                assertEquals(beforeCount + 1, rule.onAllNodesWithText(expectedResponse).fetchSemanticsNodes().size)
                rule.onNodeWithContentDescription(playLabel).assertExists()
            }
            rule.runOnIdle { session.next(attempt) }
            if (i < 5) {
                rule.onNodeWithText(actionLabel).assertDoesNotExist()
                rule.onNodeWithText(replyLabel).assertDoesNotExist()
                rule.onNodeWithContentDescription(playLabel).assertDoesNotExist()
            }
        }
        assertTrue(session.phase.value is ScenePracticeSession.Phase.Finished)
    }
    @Test fun firstTraditional() = runFlow(UiLanguage.ZhHant, false)
    @Test fun firstSimplified() = runFlow(UiLanguage.ZhHans, false)
    @Test fun reviewTraditional() = runFlow(UiLanguage.ZhHant, true)
    @Test fun reviewSimplified() = runFlow(UiLanguage.ZhHans, true)
}
