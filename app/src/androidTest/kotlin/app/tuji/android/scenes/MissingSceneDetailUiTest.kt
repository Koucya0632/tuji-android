package app.tuji.android.scenes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.R
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneCacheState
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneNetwork
import app.tuji.android.core.scenes.SceneRemote
import app.tuji.android.core.scenes.SceneStore
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MissingSceneDetailUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun missingDetailShowsSceneWhenItsPackageArrivesLater() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = SceneId("late-scene")
        val text = """{"schemaVersion":4,"id":"late-scene","revision":1,"destination":"japan",
            "audience":{"primary":"travel"},"access":"free",
            "title":{"zh-Hant":"Late scene","zh-Hans":"Late scene","en":"Late scene"},
            "summary":{"zh-Hant":"Summary","zh-Hans":"Summary","en":"Summary"},"questions":[{
            "id":"late-scene.q1","kind":"screen","goal":{"zh-Hant":"Goal","zh-Hans":"Goal","en":"Goal"},
            "phrasings":[{"id":"late-scene.q1.p1","role":"first","speaker":"screen","speed":"normal","ambience":false,
                "screen":{"heading":"Screen","buttons":[],"interaction":"read-only","choiceOrder":["a","b"]}}],
            "choices":[{"id":"a","text":{"zh-Hant":"A","zh-Hans":"A","en":"A"},"correct":true},
                {"id":"b","text":{"zh-Hant":"B","zh-Hans":"B","en":"B"},"correct":false}],
            "response":{"text":"OK"},"explanation":{"zh-Hant":"E","zh-Hans":"E","en":"E"},"wordIds":[]}]}"""
        val bytes = """{"packageVersion":1,"scene":$text,"media":[]}""".toByteArray()
        val file = SceneStore.sha256(bytes) + ".json"
        val folder = File(context.cacheDir, "late-scene-${UUID.randomUUID()}")
        val scenes = Scenes(context, lazy { error("silent fixture must not play speech") }, object : SceneRemote {
            override suspend fun index() = RemoteSceneIndex(
                channel = "published", catalogRevision = 1, filesBase = "fixture:",
                groups = listOf(RemoteSceneIndex.Group("fixture", LocalizedText("Fixture", "Fixture", "Fixture"), listOf(id))),
                scenes = listOf(RemoteSceneIndex.Entry(id, 1, 4, "japan", file)),
            )
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray {
                check(name == file)
                return bytes
            }
        }, object : SceneNetwork { override val online = true; override val allowsAutoDownload = true }, folder)
        try {
            rule.setContent { TujiTheme {
                val state by scenes.library.cacheState.collectAsState()
                if (SceneCacheStatus(state, {}, scenes.library::retryCacheLoad)) {
                    SceneDetailScreen(scenes, id, UiLanguage.En, false, onBack = {}, onPractise = {}, onUnlock = {})
                }
            } }
            rule.waitUntil(5_000) { scenes.library.cacheState.value == SceneCacheState.Ready }
            rule.onNodeWithText(context.getString(R.string.scene_not_found)).assertIsDisplayed()
            rule.runOnIdle { scenes.library.refresh(Destination.JAPAN, isMember = false) }
            rule.waitUntil(15_000) { scenes.catalog.value.scene(id)?.media?.isReady == true }
            rule.onNodeWithText("Late scene").assertIsDisplayed()
            rule.onNodeWithText(context.getString(R.string.scene_not_found)).assertDoesNotExist()
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test fun missingSceneKeepsAWorkingBackButtonAfterCacheLoads() = checkBack(small = false)

    @Test fun missingSceneKeepsAWorkingBackButtonWithLargeText() = checkBack(small = true)

    private fun checkBack(small: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.cacheDir, "missing-scene-${UUID.randomUUID()}")
        val scenes = Scenes(context, lazy { error("missing scene must not play speech") }, object : SceneRemote {
            override suspend fun index(): RemoteSceneIndex = error("offline fixture")
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray = error("offline fixture")
        }, object : SceneNetwork { override val online = false; override val allowsAutoDownload = false }, folder)
        val backCount = AtomicInteger()
        try {
            rule.setContent { TujiTheme {
                val state by scenes.library.cacheState.collectAsState()
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides if (small) Density(density.density, 2f) else density) {
                    Box(if (small) Modifier.size(320.dp, 240.dp) else Modifier) {
                        if (SceneCacheStatus(state, { backCount.incrementAndGet() }, scenes.library::retryCacheLoad)) {
                            SceneDetailScreen(scenes, SceneId("missing-scene"), UiLanguage.En, false,
                                onBack = { backCount.incrementAndGet() }, onPractise = {}, onUnlock = {}, online = false)
                        }
                    }
                }
            } }
            rule.waitUntil(5_000) { scenes.library.cacheState.value == SceneCacheState.Ready }
            rule.onNodeWithText(context.getString(R.string.scene_not_found)).assertIsDisplayed()
            rule.onNodeWithContentDescription(context.getString(R.string.scene_back)).assertIsDisplayed().performClick()
            assertEquals(1, backCount.get())
        } finally {
            folder.deleteRecursively()
        }
    }
}
