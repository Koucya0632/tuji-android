package app.tuji.android.scenes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.model.Word
import app.tuji.android.core.scenes.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Synthetic, silent schema 4 data; production library and screens, test-only navigation. */
class Schema4DeliveryFlowTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun downloadedSceneOpensFromListAndProtectsWordsUntilCorrect() = runFlow(skip = false)

    @Test fun downloadedSceneKeepsProtectedWordsHiddenAfterSkip() = runFlow(skip = true)

    private fun runFlow(skip: Boolean) {
        val text = """{"schemaVersion":4,"id":"fixture-delivery","revision":1,"destination":"japan",
          "audience":{"primary":"travel"},"access":"free",
          "title":{"zh-Hant":"Schema 4 route test","zh-Hans":"Schema 4 route test","en":"Schema 4 route test"},
          "summary":{"zh-Hant":"Synthetic scene","zh-Hans":"Synthetic scene","en":"Synthetic scene"},"questions":[{
          "id":"fixture-delivery.q1","kind":"screen",
          "goal":{"zh-Hant":"SECRET GOAL","zh-Hans":"SECRET GOAL","en":"SECRET GOAL"},
          "beforeQuestion":{"zh-Hant":"Neutral context","zh-Hans":"Neutral context","en":"Neutral context"},
          "wordReveal":"afterResolution","wordIds":["door"],
          "phrasings":[{"id":"fixture-delivery.q1.p1","role":"first","speaker":"screen","speed":"normal","ambience":false,
            "screen":{"heading":"Synthetic screen","buttons":[],"interaction":"read-only","choiceOrder":["a","b"]}}],
          "choices":[{"id":"a","text":{"zh-Hant":"Correct choice","zh-Hans":"Correct choice","en":"Correct choice"},"correct":true},
            {"id":"b","text":{"zh-Hant":"Wrong choice","zh-Hans":"Wrong choice","en":"Wrong choice"},"correct":false}],
          "response":{"text":"OK"},"explanation":{"zh-Hant":"Explanation","zh-Hans":"Explanation","en":"Explanation"}}]}"""
        val packageBytes = """{"packageVersion":1,"scene":$text,"media":[]}""".toByteArray()
        val packageFile = SceneStore.sha256(packageBytes) + ".json"
        val id = SceneId("fixture-delivery")
        val requests = AtomicInteger()
        val remote = object : SceneRemote {
            override suspend fun index() = RemoteSceneIndex(
                channel = "published", catalogRevision = 1, filesBase = "fixture:",
                groups = listOf(RemoteSceneIndex.Group("fixture", LocalizedText("Fixture", "Fixture", "Fixture"), listOf(id))),
                scenes = listOf(RemoteSceneIndex.Entry(id, 1, 4, "japan", packageFile)),
            )
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray {
                check(name == packageFile)
                requests.incrementAndGet()
                return packageBytes
            }
        }
        val token = UUID.randomUUID().toString()
        val directory = File(context.cacheDir, "schema4-flow-$token")
        val owner = "schema4-flow-$token"
        val progressFile = File(context.filesDir, "scenes/$owner.json")
        val scenes = Scenes(context, lazy { error("silent fixture must not use speech") }, remote,
            object : SceneNetwork { override val online = true; override val allowsAutoDownload = true }, directory)
        val fakeWord = SceneWord(Word(id = "door", word = "FAKE_DOOR_WORD"), isLocked = false)
        val related: (List<String>) -> List<SceneWord> = { ids -> if ("door" in ids) listOf(fakeWord) else emptyList() }
        try {
            rule.runOnIdle { scenes.library.refresh(Destination.JAPAN, isMember = false) }
            rule.waitUntil(15_000) { scenes.catalog.value.scene(id)?.media?.isReady == true }
            assertEquals(1, requests.get())
            rule.setContent {
                TujiTheme {
                    var page by remember { mutableStateOf("list") }
                    when (page) {
                        "list" -> SceneListScreen(scenes, Destination.JAPAN, UiLanguage.En, false,
                            onBack = {}, onOpen = { if (it == id) page = "detail" })
                        "detail" -> SceneDetailScreen(scenes, id, UiLanguage.En, false,
                            onBack = { page = "list" }, onPractise = { page = "practice" }, onUnlock = {},
                            relatedWords = related, ownerId = owner)
                        else -> ScenePracticeScreen(scenes, id, null, owner, UiLanguage.En, false,
                            onClose = { page = "detail" }, onDone = { page = "detail" }, onUnlock = {}, relatedWords = related)
                    }
                }
            }
            rule.onNodeWithText("Schema 4 route test").performScrollTo().performClick()
            rule.onNodeWithText("FAKE_DOOR_WORD").assertDoesNotExist()
            rule.onNodeWithText("SECRET GOAL").assertDoesNotExist()
            rule.onNodeWithText(context.getString(R.string.scene_start)).performScrollTo().performClick()
            rule.onNodeWithText("Neutral context").assertIsDisplayed()
            rule.onNodeWithText("FAKE_DOOR_WORD").assertDoesNotExist()
            rule.onNodeWithTag("scene-confirm-context").performScrollTo().performClick()
            if (skip) {
                rule.onNodeWithTag("scene-skip-question").performScrollTo().performClick()
                rule.onNodeWithText(context.getString(R.string.scene_skipped_message)).assertIsDisplayed()
                rule.onNodeWithText("FAKE_DOOR_WORD").assertDoesNotExist()
            } else {
                rule.onNodeWithText("Wrong choice").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_DOOR_WORD").assertDoesNotExist()
                rule.onNodeWithText("Correct choice").performScrollTo().performClick()
                rule.onNodeWithText("FAKE_DOOR_WORD").performScrollTo().assertIsDisplayed()
            }
        } finally {
            directory.deleteRecursively()
            progressFile.delete()
        }
    }
}
