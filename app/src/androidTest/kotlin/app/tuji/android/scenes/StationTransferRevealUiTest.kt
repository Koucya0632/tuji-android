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

/** Unapproved candidate; fake word and playback. The original audio is never loaded. */
class StationTransferRevealUiTest {
    @get:Rule val rule = createComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    private fun candidate(): PracticeScene {
        val bytes = instrumentation.context.assets.open("station-transfer-reveal-candidate.json").use { it.readBytes() }
        assertEquals("d1551457f9a71478274a4836491318fd38a28b35ab4b424f891f277c484d6418", MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        val all = root.getJSONArray("questions")
        val question = (0 until all.length()).map { all.getJSONObject(it) }.single { it.getString("id") == "station-transfer.transfer-station" }
        check(!question.has("wordIds"))
        check(question.getString("wordReveal") == "afterResolution")
        // This fake ID is a test fixture, not an atlas decision.
        question.put("wordIds", JSONArray().put("test-transfer-word"))
        root.put("questions", JSONArray().put(question))
        root.remove("stage")
        return SceneCatalog.json.decodeFromString(PracticeScene.serializer(), root.toString())
    }

    private fun runCase(skip: Boolean) {
        val scene = candidate()
        val question = scene.questions.single()
        val directory = File(context.cacheDir, "station-reveal-${System.nanoTime()}")
        val store = SceneProgressStore(File(directory, "progress")).apply { use("fixture") }
        val session = ScenePracticeSession(scene, store)
        val scenes = Scenes(context, lazy { error("no TTS") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("no network")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("no network")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, File(directory, "packages"))
        val audio = scenes.audio(null)
        val simulatedPlays = AtomicInteger()
        val related = listOf(SceneWord(Word(id = "test-transfer-word", word = "FAKE_TRANSFER_WORD"), isLocked = false))
        try {
            rule.setContent { TujiTheme {
                val phase by session.phase.collectAsState()
                val now = phase as? ScenePracticeSession.Phase.Practising
                if (now != null) Column {
                    key(now.step) {
                        val step = session.steps[now.step]
                        StagedQuestion(scenes, audio, session, scene, now.step, step, question, null, now.question,
                            route = null, entered = true, language = UiLanguage.ZhHant, related = related, onOpenWord = {},
                            playLine = { _, _, _ -> simulatedPlays.incrementAndGet() }, onEnter = {})
                    }
                }
            } }
            rule.onNodeWithText("FAKE_TRANSFER_WORD").assertDoesNotExist()
            if (skip) {
                rule.onNodeWithTag("scene-skip-question").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_TRANSFER_WORD").assertDoesNotExist()
                rule.onNodeWithText(context.getString(R.string.scene_skipped_message)).assertIsDisplayed()
            } else {
                rule.onNodeWithText("在みどり台換青線").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_TRANSFER_WORD").assertDoesNotExist()
                rule.onNodeWithText("在桜町換綠線").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_TRANSFER_WORD").performScrollTo().assertIsDisplayed()
            }
        } finally {
            instrumentation.runOnMainSync { audio.close() }
            directory.deleteRecursively()
        }
    }

    @Test fun wordAppearsOnlyAfterCorrectAnswer() = runCase(skip = false)
    @Test fun skipDoesNotRevealWord() = runCase(skip = true)
}
