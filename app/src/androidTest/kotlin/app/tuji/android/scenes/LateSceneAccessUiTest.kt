package app.tuji.android.scenes

import android.content.Context
import android.media.AudioManager
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.AccountRoute
import app.tuji.android.AppRoute
import app.tuji.android.LearningData
import app.tuji.android.NavStack
import app.tuji.android.R
import app.tuji.android.SceneRoute
import app.tuji.android.ShellContext
import app.tuji.android.ShellModels
import app.tuji.android.TujiApplication
import app.tuji.android.account.AccountViewModel
import app.tuji.android.account.ProgressStore
import app.tuji.android.atlas.CardsSourceStore
import app.tuji.android.atlas.CatalogStore
import app.tuji.android.atlas.MasteryStore
import app.tuji.android.atlas.SearchViewModel
import app.tuji.android.community.CommunitySearchViewModel
import app.tuji.android.community.CommunityViewModel
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Entitlement
import app.tuji.android.core.model.AudioTurn
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.LearningDirection
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.model.UserSettings
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneCacheState
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneNetwork
import app.tuji.android.core.scenes.SceneRemote
import app.tuji.android.core.scenes.SceneStore
import app.tuji.android.core.study.CompletionReadout
import app.tuji.android.core.study.TodayInputs
import app.tuji.android.manage.AtlasManageViewModel
import app.tuji.android.manage.MyCollectionsViewModel
import app.tuji.android.today.TodayViewModel
import app.tuji.android.study.TtsSpeaker
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Rule
import org.junit.Test

class LateSceneAccessUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun latePaidSceneRedirectsFreeAccountBeforeDisplayingItsContents() =
        checkLateScene("lifetime", Entitlement(), "membership")

    @Test fun lateFreeSceneRemainsVisibleToFreeAccount() =
        checkLateScene("free", Entitlement(), "scene")

    @Test fun latePaidSceneRemainsVisibleToMember() =
        checkLateScene("lifetime", Entitlement(plan = "pro"), "scene")

    @Test fun latePaidSceneWaitsWhileEntitlementIsUnknown() =
        checkLateScene("lifetime", null, "waiting")

    @Test fun practicingSceneRedirectsWhenNewRevisionBecomesPaid() =
        checkLateScene("free", Entitlement(), "practice-change")

    @Test fun practiceAudioStopsWhenNewRevisionBecomesPaid() =
        checkLateScene("free", Entitlement(), "audio-change")

    private fun checkLateScene(access: String, entitlement: Entitlement?, outcome: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as TujiApplication
        val id = SceneId("late-paid-fixture")
        val audioCase = outcome == "audio-change"
        // Generated silence: ffmpeg anullsrc, 16 kHz mono, 60 s, MP3 at 16 kbps.
        // It lasts longer than all timeouts after playback starts, so natural
        // completion cannot satisfy the stop assertion.
        val silence = if (audioCase) InstrumentationRegistry.getInstrumentation().context.assets
            .open("scene-test-silence-60s.mp3").use { it.readBytes() } else byteArrayOf()
        val audioFile = SceneStore.sha256(silence) + ".mp3"
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val baseline = audioManager.activePlaybackConfigurations.size
        val phrasing = if (audioCase) """{"id":"late-paid-fixture.q1.p1","role":"first","speaker":"staff",
            "speed":"normal","ambience":false,"text":"Synthetic silence","voice":"test","audio":"silence.mp3"}"""
        else """{"id":"late-paid-fixture.q1.p1","role":"first","speaker":"screen","speed":"normal","ambience":false,
            "screen":{"heading":"Screen","buttons":[],"interaction":"read-only","choiceOrder":["a","b"]}}"""
        val media = if (audioCase) """[{"name":"silence.mp3","file":"$audioFile","bytes":${silence.size}}]""" else "[]"
        fun packageBytes(revision: Int, access: String): ByteArray {
            val text = """{"schemaVersion":4,"id":"late-paid-fixture","revision":$revision,"destination":"japan",
          "audience":{"primary":"travel"},"access":"$access",
          "title":{"zh-Hant":"PAID CONTENT","zh-Hans":"PAID CONTENT","en":"PAID CONTENT"},
          "summary":{"zh-Hant":"Summary","zh-Hans":"Summary","en":"Summary"},"questions":[{
          "id":"late-paid-fixture.q1","kind":"${if (audioCase) "listening" else "screen"}","goal":{"zh-Hant":"Goal","zh-Hans":"Goal","en":"Goal"},
          "beforeQuestion":{"zh-Hant":"PRACTICE ACTIVE","zh-Hans":"PRACTICE ACTIVE","en":"PRACTICE ACTIVE"},
          "phrasings":[$phrasing],
          "choices":[{"id":"a","text":{"zh-Hant":"A","zh-Hans":"A","en":"A"},"correct":true},
            {"id":"b","text":{"zh-Hant":"B","zh-Hans":"B","en":"B"},"correct":false}],
          "response":{"text":"OK"},"explanation":{"zh-Hant":"E","zh-Hans":"E","en":"E"},"wordIds":[]}]}"""
            return """{"packageVersion":1,"scene":$text,"media":$media}""".toByteArray()
        }
        val version = AtomicInteger(1)
        val bytes1 = packageBytes(1, access)
        val bytes2 = packageBytes(2, "lifetime")
        val files = listOf(bytes1, bytes2).associateBy { SceneStore.sha256(it) + ".json" } +
            if (audioCase) mapOf(audioFile to silence) else emptyMap()
        val file1 = SceneStore.sha256(bytes1) + ".json"
        val file2 = SceneStore.sha256(bytes2) + ".json"
        val folder = File(context.cacheDir, "late-paid-${UUID.randomUUID()}")
        val owner = if (outcome == "practice-change" || audioCase) "practice-access-${UUID.randomUUID()}" else null
        val scenes = Scenes(context, lazy { TtsSpeaker(context, AudioTurn()) }, object : SceneRemote {
            override suspend fun index() = RemoteSceneIndex(
                channel = "published", catalogRevision = version.get(), filesBase = "fixture:",
                groups = listOf(RemoteSceneIndex.Group("fixture", LocalizedText("Fixture", "Fixture", "Fixture"), listOf(id))),
                scenes = listOf(RemoteSceneIndex.Entry(id, version.get(), 4, "japan", if (version.get() == 1) file1 else file2)),
            )
            override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray {
                return checkNotNull(files[name])
            }
        }, object : SceneNetwork { override val online = true; override val allowsAutoDownload = true }, folder)
        try {
            rule.setContent {
                var nav by remember { mutableStateOf(NavStack(listOf(AppRoute.Today, SceneRoute.Detail(id.raw)))) }
                val direction = LearningDirection.ZH_JA
                val account = remember { AccountViewModel(app.atlas, app.atlas) }
                val community = remember { CommunityViewModel(app.atlas, app.atlas, app.atlas, app.atlas, direction) }
                val models = ShellModels(
                    account = account, accountState = AccountViewModel.State(entitlement = entitlement),
                    today = remember { TodayViewModel(app.study, direction) }, community = community,
                    communitySearch = remember { CommunitySearchViewModel(app.atlas, direction, { community.blockList }) },
                    search = remember { SearchViewModel(app.catalogReading, { emptyList() }, "en", direction) },
                    manage = remember { AtlasManageViewModel(app.atlas, direction.targetLanguage) },
                    myCollections = remember { MyCollectionsViewModel(app.atlas, direction.targetLanguage) },
                )
                val learning = LearningData(CatalogStore.Contents(), MasteryStore.Scores(), CardsSourceStore.Personal(),
                    ProgressStore.Snapshot(), emptyList(), emptyList(),
                    CompletionReadout(CompletionReadout.Inputs(false, emptyList(), 0, 0, 0, 0)), TodayInputs())
                val shell = ShellContext(app, { nav }, { nav = it }, UserSettings(learningDirection = "zh-ja"),
                    UiLanguage.En, owner, entitlement, learning, models, rememberCoroutineScope())
                TujiTheme {
                    when (val route = nav.current) {
                        is SceneRoute -> SceneHost(route, shell, scenes)
                        AccountRoute.Membership -> Text("MEMBERSHIP")
                        else -> Text("OTHER")
                    }
                }
            }
            rule.waitUntil(5_000) { scenes.library.cacheState.value == SceneCacheState.Ready }
            rule.onNodeWithText(context.getString(R.string.scene_not_found)).assertIsDisplayed()
            rule.runOnIdle { scenes.library.refresh(Destination.JAPAN, isMember = true) }
            rule.waitUntil(15_000) { scenes.catalog.value.scene(id)?.media?.isReady == true }
            when (outcome) {
                "membership" -> {
                    rule.onNodeWithText("PAID CONTENT").assertDoesNotExist()
                    rule.onNodeWithText("MEMBERSHIP").assertIsDisplayed()
                }
                "scene" -> {
                    rule.onNodeWithText("PAID CONTENT").assertIsDisplayed()
                    rule.onNodeWithText("MEMBERSHIP").assertDoesNotExist()
                }
                "waiting" -> {
                    rule.onNodeWithText("PAID CONTENT").assertDoesNotExist()
                    rule.onNodeWithText("MEMBERSHIP").assertDoesNotExist()
                }
                "practice-change" -> {
                    rule.onNodeWithText(context.getString(R.string.scene_start)).performScrollTo().performClick()
                    rule.onNodeWithText("PRACTICE ACTIVE").assertIsDisplayed()
                    version.set(2)
                    rule.runOnIdle { scenes.library.refresh(Destination.JAPAN, isMember = true) }
                    rule.waitUntil(15_000) { scenes.catalog.value.scene(id)?.revision == 2 }
                    rule.onNodeWithText("PRACTICE ACTIVE").assertDoesNotExist()
                    rule.onNodeWithText("MEMBERSHIP").assertIsDisplayed()
                }
                "audio-change" -> {
                    rule.onNodeWithText(context.getString(R.string.scene_start)).performScrollTo().performClick()
                    rule.onNodeWithTag("scene-confirm-context").performScrollTo().performClick()
                    rule.waitUntil(8_000) { audioManager.activePlaybackConfigurations.size > baseline }
                    version.set(2)
                    rule.runOnIdle { scenes.library.refresh(Destination.JAPAN, isMember = true) }
                    rule.waitUntil(15_000) { scenes.catalog.value.scene(id)?.revision == 2 }
                    rule.onNodeWithText("MEMBERSHIP").assertIsDisplayed()
                    rule.waitUntil(8_000) { audioManager.activePlaybackConfigurations.size == baseline }
                }
                else -> error("unknown outcome")
            }
        } finally {
            folder.deleteRecursively()
            owner?.let { File(context.filesDir, "scenes/$it.json").delete() }
            owner?.let { File(context.filesDir, "scenes/$it.json.lock").delete() }
        }
    }
}
