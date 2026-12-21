package app.tuji.android.scenes

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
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
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Unapproved customer-role scene; no real playback or word catalog used. */
class CashierCandidateUiTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun candidate(): PracticeScene {
        val bytes = instrumentation.context.assets.open("cashier-candidate.json").use { it.readBytes() }
        assertEquals("113c3649e70903dda28b7059b0dc0b3840df20b1ee557d35dc1987cc41b1bc73", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val all = root.getJSONArray("questions")
        val q = (0 until all.length()).map { all.getJSONObject(it) }.single { it.getString("id") == "konbini-cashier-shift.konbini-05" }
        check(q.getJSONArray("wordIds").getString(0) == "chopsticks")
        root.put("questions", JSONArray().put(q))
        return SceneCatalog.json.decodeFromString(PracticeScene.serializer(), root.toString())
    }
    private fun runCase(variant: Int, language: UiLanguage, wrong: String, correct: String) {
        val scene = candidate()
        val q = scene.questions.single()
        val directory = File(context.cacheDir, "cashier-${System.nanoTime()}")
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
        val played = AtomicReference<String>()
        try {
            rule.setContent { TujiTheme {
                val phase by session.phase.collectAsState()
                val now = phase as? ScenePracticeSession.Phase.Practising
                if (now != null) Column {
                    key(now.step) {
                        val step = session.steps[now.step]
                        StagedQuestion(scenes, audio, session, scene, now.step, step, q, null, now.question,
                            route = null, entered = true, language = language, related = emptyList(), onOpenWord = {},
                            playLine = { _, line, _ -> played.set(line.text) }, onEnter = {})
                    }
                }
            } }
            rule.onNodeWithText(context.getString(R.string.scene_speaker_customer)).assertIsDisplayed()
            rule.waitForIdle()
            assertEquals(q.phrasings[variant - 1].spoken?.text, played.get())
            rule.onNodeWithText(wrong).performScrollTo().performClick()
            rule.onNodeWithText("二膳ですね。").assertDoesNotExist()
            rule.onNodeWithText(correct).performScrollTo().performClick()
            rule.onNodeWithText("二膳ですね。").performScrollTo().assertIsDisplayed()
        } finally {
            instrumentation.runOnMainSync { audio.close() }
            directory.deleteRecursively()
        }
    }
    @Test fun firstTraditional() = runCase(1, UiLanguage.ZhHant, "準備一雙", "準備兩雙筷子")
    @Test fun reviewSimplified() = runCase(2, UiLanguage.ZhHans, "准备一双", "准备两双筷子")
    @Test fun finalReviewEnglish() = runCase(3, UiLanguage.En, "One pair", "Prepare two pairs of chopsticks")
}
