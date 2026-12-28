package app.tuji.android.scenes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import app.tuji.android.LightSystemMarks
import app.tuji.android.ProvideAppLanguage
import app.tuji.android.TujiApplication
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiFace
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneNetwork
import app.tuji.android.core.scenes.SceneRemote
import app.tuji.android.core.scenes.SceneStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * The 場面 list and a 場面 page while a 場面 downloads, so they can be looked
 * at without the server — and a bundled 場面's practice, to see its photos and
 * props. Debug builds only:
 *
 *     adb shell am start -n app.tuji.android.debug/app.tuji.android.scenes.SceneDownloadDemoActivity --es state downloading
 *
 * `state` is list, draft (the list as the debug app shows a draft catalogue),
 * waiting, downloading, failed, offline or practice (with
 * `scene`, a bundled id); `lang` is a wire language (zh-Hant, the default,
 * zh-Hans, en, ja). Two 場面 copied from the app's own, under new ids, stand
 * in for ones the server published; their clips stop at four in ten.
 */
class SceneDownloadDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as TujiApplication
        val state = intent.getStringExtra("state") ?: "downloading"
        val language = UiLanguage.entries.firstOrNull { it.wire == intent.getStringExtra("lang") } ?: UiLanguage.ZhHant
        val folder = File(cacheDir, "scene-download-demo").apply { deleteRecursively() }
        val network = DemoNetwork(autoDownload = state in setOf("list", "draft", "downloading"))
        val remote = DemoRemote(this, state, network)
        val scenes = if (state == "practice") app.scenes else Scenes(this, lazy { app.speech }, remote, network, folder)
        if (state != "practice") scenes.library.refresh(Destination.JAPAN, isMember = true)
        setContent {
            TujiTheme(face = TujiFace.forUiLanguage(language.wire)) {
                ProvideAppLanguage(language) {
                    // A 場面 page and the practice start at the very top of the window.
                    val inside = if (state == "list" || state == "draft") Modifier.safeDrawingPadding() else Modifier
                    LightSystemMarks(clock = inside == Modifier, handle = state == "practice")
                    Box(Modifier.fillMaxSize().background(TujiColor.Paper).then(inside)) {
                        when (state) {
                            "list", "draft" -> SceneListScreen(scenes, Destination.JAPAN, language, isMember = true, onBack = ::finish, onOpen = {})
                            "practice" -> ScenePracticeScreen(
                                scenes, SceneId(intent.getStringExtra("scene") ?: "konbini-checkout"), null, language,
                                isMember = true, onClose = ::finish, onUnlock = {},
                            )
                            else -> {
                                val online by remote.online.collectAsState()
                                SceneDetailScreen(
                                    scenes, DemoRemote.FIRST, language, isMember = true,
                                    onBack = ::finish, onPractise = {}, onUnlock = {}, online = online,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private class DemoNetwork(autoDownload: Boolean) : SceneNetwork {
    @Volatile override var online = true

    @Volatile override var allowsAutoDownload = autoDownload
}

/** Serves two 場面 made from the app's own; clips come up to 41% and then never. */
private class DemoRemote(activity: ComponentActivity, private val state: String, private val network: DemoNetwork) : SceneRemote {
    val online = kotlinx.coroutines.flow.MutableStateFlow(true)
    private val files = mutableMapOf<String, ByteArray>()
    private val index: RemoteSceneIndex
    private var served = 0
    private val clips: Int

    init {
        val json = Json { ignoreUnknownKeys = true }
        val entries = mutableListOf<RemoteSceneIndex.Entry>()
        var clipCount = 0
        listOf(FIRST to "airport-check-in", SECOND to "post-office").forEach { (id, from) ->
            val raw = activity.assets.open("scenes/$from.json").bufferedReader().use { it.readText() }
            val scene = json.parseToJsonElement(raw).jsonObject
            val renamed = JsonObject(scene + ("id" to JsonPrimitive(id.raw)))
            val names = mutableSetOf<String>()
            fun collect(element: kotlinx.serialization.json.JsonElement) {
                when (element) {
                    is JsonObject -> element.forEach { (key, value) ->
                        if ((key == "audio" || key == "clip") && value is JsonPrimitive && value.isString && value.content.endsWith(".mp3")) names += value.content
                        collect(value)
                    }
                    is kotlinx.serialization.json.JsonArray -> element.forEach(::collect)
                    else -> Unit
                }
            }
            collect(scene["questions"]!!)
            scene["stage"]?.let(::collect)
            val media = names.sorted().joinToString(",") { name ->
                val bytes = ByteArray(1000) { (name.hashCode() + it).toByte() }
                val file = SceneStore.sha256(bytes) + ".mp3"
                files[file] = bytes
                """{"name":"$name","file":"$file","bytes":1000}"""
            }
            if (id == FIRST) clipCount = names.size
            val text = """{"packageVersion":1,"scene":$renamed,"media":[$media]}""".toByteArray()
            val file = SceneStore.sha256(text) + ".json"
            files[file] = text
            entries += RemoteSceneIndex.Entry(id, 1, 3, "japan", file, draft = state == "draft")
        }
        clips = clipCount
        index = RemoteSceneIndex(
            channel = if (state == "draft") "draft" else "published",
            catalogRevision = 1,
            code = if (state == "draft") "1a2b3c4d" else null,
            filesBase = "demo:",
            groups = listOf(RemoteSceneIndex.Group("airport", LocalizedText("機場", "机场", "Airport"), listOf(FIRST, SECOND))),
            scenes = entries,
        )
    }

    override suspend fun index(): RemoteSceneIndex = index

    override suspend fun file(name: String, base: String, anyNetwork: Boolean): ByteArray {
        val bytes = files[name] ?: throw IOException("HTTP 404")
        if (name.endsWith(".json")) {
            if (state == "offline") {
                network.online = false
                online.value = false
            }
            return bytes
        }
        if (state == "failed") throw IOException("HTTP 503")
        // waiting: nothing comes; otherwise four in ten, then nothing more.
        if (served >= if (state == "waiting") 0 else clips * 4 / 10) awaitCancellation()
        served++
        return bytes
    }

    companion object {
        val FIRST = SceneId("demo-airport")
        val SECOND = SceneId("demo-post")
    }
}
