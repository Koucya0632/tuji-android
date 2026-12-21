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
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Unapproved candidate. Missing roles are test-only scaffolding, never a content decision. */
class WardResidenceCandidateUiTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun candidate(): PracticeScene {
        val bytes = instrumentation.context.assets.open("ward-move02-candidate.json").use { it.readBytes() }
        assertEquals("b932c25de6519b300ed674dbd57b93cbed53ba357c5ad19dae7a9a74f69d14a9", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val all = root.getJSONArray("questions")
        val q = (0 until all.length()).map { all.getJSONObject(it) }.single { it.getString("id") == "ward-office-move-in.move-02" }
        val phrasings = q.getJSONArray("phrasings")
        for (index in 0 until phrasings.length()) {
            val phrasing = phrasings.getJSONObject(index)
            check(!phrasing.has("role"))
            phrasing.put("role", if (index == 0) "first" else "review")
        }
        root.put("questions", JSONArray().put(q))
        return SceneCatalog.json.decodeFromString(PracticeScene.serializer(), root.toString())
    }

    private fun runCase(skip: Boolean) {
        val scene = candidate()
        val q = scene.questions.single()
        val directory = File(context.cacheDir, "ward-move02-${System.nanoTime()}")
        val store = SceneProgressStore(File(directory, "progress")).apply { use("fixture") }
        val session = ScenePracticeSession(scene, store)
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(directory, "packages"))
        val audio = scenes.audio(null)
        val plays = AtomicInteger()
        val related = listOf(SceneWord(Word(id = "residence-card", word = "FAKE_RESIDENCE_WORD"), isLocked = false))
        try {
            rule.setContent { TujiTheme {
                val phase by session.phase.collectAsState()
                val now = phase as? ScenePracticeSession.Phase.Practising
                if (now != null) Column {
                    key(now.step) {
                        val step = session.steps[now.step]
                        StagedQuestion(scenes, audio, session, scene, now.step, step, q, null, now.question,
                            route = null, entered = true, language = UiLanguage.ZhHant, related = related, onOpenWord = {},
                            playLine = { _, _, _ -> plays.incrementAndGet() }, onEnter = {})
                    }
                }
            } }
            rule.onNodeWithText("你在區役所窗口，桌上有文件。").assertIsDisplayed()
            rule.onNodeWithText("FAKE_RESIDENCE_WORD").assertDoesNotExist()
            assertEquals(0, plays.get())
            rule.onNodeWithTag("scene-confirm-context").performClick()
            rule.onNodeWithText("FAKE_RESIDENCE_WORD").assertDoesNotExist()
            if (skip) {
                rule.onNodeWithTag("scene-skip-question").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_RESIDENCE_WORD").assertDoesNotExist()
                rule.onNodeWithText(context.getString(R.string.scene_skipped_message)).assertIsDisplayed()
            } else {
                rule.onNodeWithText("交學生證").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_RESIDENCE_WORD").assertDoesNotExist()
                rule.onNodeWithText("出示在留卡").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_RESIDENCE_WORD").performScrollTo().assertIsDisplayed()
            }
        } finally {
            instrumentation.runOnMainSync { audio.close() }
            directory.deleteRecursively()
        }
    }
    @Test fun wordAppearsOnlyAfterCorrectAnswer() = runCase(skip = false)
    @Test fun skipNeverRevealsWord() = runCase(skip = true)
}
