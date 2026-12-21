package app.tuji.android.scenes

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.model.Word
import app.tuji.android.core.scenes.*
import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Unadopted Australian content; the synthetic word has no image and no audio is played. */
class AustraliaTutorialPortalCandidateUiTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun candidate(suffix: String): PracticeScene {
        val bytes = instrumentation.context.assets.open("au-tutorial-portal-candidate.json").use { it.readBytes() }
        assertEquals("8ce5e9769ffc5182bdc3ba26c6f33629ef5ccf57292f8aaa6041944abb357082", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val questions = root.getJSONArray("questions")
        val question = (0 until questions.length()).map { questions.getJSONObject(it) }
            .single { it.getString("id") == "au-tutorial.tutorial-$suffix" }
        root.put("questions", JSONArray().put(question))
        return SceneCatalog.json.decodeFromString(PracticeScene.serializer(), root.toString())
    }

    private fun runCase(suffix: String, skip: Boolean, language: UiLanguage) {
        val scene = candidate(suffix)
        val question = scene.questions.single()
        val directory = File(context.cacheDir, "au-portal-${System.nanoTime()}")
        val store = SceneProgressStore(File(directory, "progress")).apply { use("fixture") }
        val session = ScenePracticeSession(scene, store)
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(directory, "packages"))
        val audio = scenes.audio(null)
        val related = listOf(SceneWord(Word(id = "student-portal", word = "SYNTHETIC PORTAL WORD"), isLocked = false))
        val traditional = language == UiLanguage.ZhHant
        val contextText = if (suffix == "03") {
            if (traditional) "作業已備妥，等待 tutor 說明交件方式。" else "作业已准备好，等待 tutor 说明提交方式。"
        } else {
            if (traditional) "你想申請延期，等待 tutor 說明怎麼申請。" else "你想申请延期，等待 tutor 说明怎么申请。"
        }
        val wrong = if (suffix == "03") "印出放桌上" else if (traditional) "自動延後一週" else "自动延后一周"
        val correct = if (suffix == "03") {
            if (traditional) "上傳至 student portal" else "上传至 student portal"
        } else {
            if (traditional) "透過 portal 申請延期" else "通过 portal 申请延期"
        }
        try {
            rule.setContent { TujiTheme {
                val phase by session.phase.collectAsState()
                val now = phase as? ScenePracticeSession.Phase.Practising
                if (now != null) Column {
                    key(now.step) {
                        val step = session.steps[now.step]
                        StagedQuestion(scenes, audio, session, scene, now.step, step, question, null, now.question,
                            route = null, entered = true, language = language, related = related, onOpenWord = {},
                            playLine = { _, _, _ -> }, onEnter = {})
                    }
                }
            } }
            rule.onNodeWithText(contextText).assertIsDisplayed()
            rule.onNodeWithText("SYNTHETIC PORTAL WORD").assertDoesNotExist()
            rule.onNodeWithTag("scene-confirm-context").performClick()
            rule.onNodeWithText(contextText).assertIsDisplayed()
            rule.onNodeWithText("SYNTHETIC PORTAL WORD").assertDoesNotExist()
            if (skip) {
                rule.onNodeWithTag("scene-skip-question").performScrollTo().performClick()
                rule.onNodeWithText(context.getString(R.string.scene_skipped_message)).assertIsDisplayed()
                rule.onNodeWithText("SYNTHETIC PORTAL WORD").assertDoesNotExist()
            } else {
                rule.onNodeWithText(wrong).performScrollTo().performClick()
                rule.onNodeWithText("SYNTHETIC PORTAL WORD").assertDoesNotExist()
                rule.onNodeWithText(correct).performScrollTo().performClick()
                rule.onNodeWithText("SYNTHETIC PORTAL WORD").performScrollTo().assertIsDisplayed()
            }
        } finally {
            instrumentation.runOnMainSync { audio.close() }
            directory.deleteRecursively()
        }
    }

    @Test fun submitTraditionalCorrect() = runCase("03", skip = false, language = UiLanguage.ZhHant)
    @Test fun submitTraditionalSkip() = runCase("03", skip = true, language = UiLanguage.ZhHant)
    @Test fun submitSimplifiedCorrect() = runCase("03", skip = false, language = UiLanguage.ZhHans)
    @Test fun submitSimplifiedSkip() = runCase("03", skip = true, language = UiLanguage.ZhHans)
    @Test fun extensionTraditionalCorrect() = runCase("05", skip = false, language = UiLanguage.ZhHant)
    @Test fun extensionTraditionalSkip() = runCase("05", skip = true, language = UiLanguage.ZhHant)
    @Test fun extensionSimplifiedCorrect() = runCase("05", skip = false, language = UiLanguage.ZhHans)
    @Test fun extensionSimplifiedSkip() = runCase("05", skip = true, language = UiLanguage.ZhHans)
}
