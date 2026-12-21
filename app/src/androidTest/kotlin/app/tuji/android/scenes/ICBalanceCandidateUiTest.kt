package app.tuji.android.scenes

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.*
import java.io.File
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Unapproved fixed content candidate; the missing vocabulary is scaffolded only in memory. */
class ICBalanceCandidateUiTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun candidate(): PracticeScene {
        val bytes = instrumentation.context.assets.open("ic-topup05-candidate.json").use { it.readBytes() }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals("445caeed20a4e0c8ce58f3ee0cae225df0b43a4e8e56e3d07a2e46df51796141", hash)
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val all = root.getJSONArray("questions")
        val question = (0 until all.length()).map { all.getJSONObject(it) }
            .single { it.getString("id") == "ic-card-top-up.topup-05" }
        check(!question.has("wordIds"))
        // Test-only: empty list is not a decision to omit an atlas dependency.
        question.put("wordIds", JSONArray())
        root.put("questions", JSONArray().put(question))
        return SceneCatalog.json.decodeFromString(PracticeScene.serializer(), root.toString())
    }

    private fun runCase(variant: Int, language: UiLanguage, before: String, answer: String, wrong: String, other: String, action: String) {
        val scene = candidate()
        val q = scene.questions.single()
        val directory = File(context.cacheDir, "ic-balance-${System.nanoTime()}")
        val store = SceneProgressStore(File(directory, "progress")).apply { use("fixture") }
        if (variant > 1) store.update { book ->
            val used = if (variant == 3) setOf(q.phrasings[1].id) else emptySet()
            book.copy(questions = mapOf(q.id to QuestionProgress(QuestionStage.AwaitingReview(LocalDay.of(2020, 1, 1)), used, if (variant == 3) 1 else 0)))
        }
        val session = ScenePracticeSession(scene, store)
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(directory, "packages"))
        val audio = scenes.audio(null)
        try {
            rule.setContent { TujiTheme {
                val phase by session.phase.collectAsState()
                val now = phase as? ScenePracticeSession.Phase.Practising
                if (now != null) Column {
                    key(now.step) {
                        val step = session.steps[now.step]
                        StagedQuestion(scenes, audio, session, scene, now.step, step, q, null, now.question,
                            route = null, entered = true, language = language, related = emptyList(), onOpenWord = {},
                            playLine = { _, _, _ -> error("silent screen should not play") }, onEnter = {})
                    }
                }
            } }
            rule.onNodeWithText(before).assertIsDisplayed()
            rule.onNodeWithText("チャージ完了").assertDoesNotExist()
            rule.onNodeWithTag("scene-response-answer").assertDoesNotExist()
            rule.onNodeWithTag("scene-confirm-context").performClick()
            rule.onNodeWithText("チャージ完了").assertIsDisplayed()
            val ay = rule.onNodeWithText(answer).fetchSemanticsNode().boundsInRoot.top
            val by = rule.onNodeWithText(wrong).fetchSemanticsNode().boundsInRoot.top
            val cy = rule.onNodeWithText(other).fetchSemanticsNode().boundsInRoot.top
            when (variant) {
                1 -> assertTrue(by < cy && cy < ay)
                2 -> assertTrue(ay < cy && cy < by)
                else -> assertTrue(by < ay && ay < cy)
            }
            rule.onNodeWithText(wrong).performScrollTo().performClick()
            rule.onNodeWithTag("scene-response-answer").assertDoesNotExist()
            rule.onNodeWithText(answer).performScrollTo().performClick()
            rule.onNodeWithTag("scene-response-answer").performScrollTo().assertIsDisplayed()
            rule.onNodeWithTag("scene-response-answer").assertTextEquals(action)
            rule.onNodeWithText(context.getString(R.string.scene_correct_answer)).assertIsDisplayed()
        } finally {
            instrumentation.runOnMainSync { audio.close() }
            directory.deleteRecursively()
        }
    }

    @Test fun protectedBalanceDetailDoesNotRevealScreenOrAnswer() {
        val scene = candidate()
        val directory = File(context.cacheDir, "ic-balance-detail-${System.nanoTime()}")
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(directory, "packages"))
        val audio = scenes.audio(null)
        try {
            rule.setContent { TujiTheme {
                LookRow(audio, scene, scene.questions.single(), 1, UiLanguage.ZhHant, emptyList(), {}, playable = true, onPick = {})
            } }
            rule.onNodeWithText(context.getString(R.string.scene_context_hidden)).assertIsDisplayed()
            rule.onNodeWithText("チャージ完了").assertDoesNotExist()
            rule.onNodeWithText("1,500 円").assertDoesNotExist()
            rule.onNodeWithText(context.getString(R.string.scene_play_response)).assertDoesNotExist()
        } finally {
            instrumentation.runOnMainSync { audio.close() }
            directory.deleteRecursively()
        }
    }

    @Test fun firstTraditional() = runCase(1, UiLanguage.ZhHant,
        "加值程序完成，請閱讀畫面並選出卡片餘額。", "1,500 円", "500 円", "1,000 円", "1,500 円")
    @Test fun reviewSimplified() = runCase(2, UiLanguage.ZhHans,
        "充值完成，请阅读屏幕并选择卡片余额。", "1,500 日元", "500 日元", "1,000 日元", "1,500 日元")
    @Test fun finalReviewEnglish() = runCase(3, UiLanguage.En,
        "The top-up is complete. Read the screen and choose the card balance.", "¥1,500", "¥500", "¥1,000", "¥1,500")
}
