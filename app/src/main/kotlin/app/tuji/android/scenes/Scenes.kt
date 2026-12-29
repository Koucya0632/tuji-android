package app.tuji.android.scenes

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.util.Log
import app.tuji.android.BuildConfig
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneBundle
import app.tuji.android.core.scenes.SceneDownload
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.SceneSessions
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.core.scenes.SceneLibrary
import app.tuji.android.core.scenes.SceneNetwork
import app.tuji.android.core.scenes.ScenePracticeSession
import app.tuji.android.core.scenes.SceneProgressStore
import app.tuji.android.core.scenes.SceneRemote
import app.tuji.android.core.scenes.SceneStore
import app.tuji.android.core.scenes.SceneResponse
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.core.scenes.StageReply
import app.tuji.android.study.TtsSpeaker
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 場面練習's app-side pieces, one per process: the 場面 read out of the APK's
 * assets with those downloaded since, this device's progress files, and the
 * player for the clips. Everything that decides lives in `core:scenes`.
 *
 * Built off the main thread (`TujiApplication.onCreate`): the library reads its
 * folder as it is made. Debug builds ask the server's draft catalogue, as on iOS.
 */
class Scenes(
    private val context: Context,
    speech: Lazy<TtsSpeaker>,
    remote: SceneRemote,
    network: SceneNetwork,
    /** Where downloaded 場面 go. Only the debug demo puts them anywhere else. */
    directory: File = File(context.filesDir, "scene-packages"),
    /** A pass began or reached its 完成頁. The debug demo reports nothing. */
    report: (SceneId, ScenePracticeSession.Milestone) -> Unit = { _, _ -> },
) {
    private val speech by speech

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Before `library`: making it already asks `hasAudio` about downloaded 場面.
    private val audioHashes = ConcurrentHashMap<String, String>()

    /** The 場面 the APK brings: the first release, which never changes. */
    private val bundled = SceneCatalog.load(read = ::read) { id, error -> Log.e(TAG, "scene $id failed to load", error) }

    val library = SceneLibrary(
        bundle = SceneBundle(bundled, ::hasAudio),
        store = SceneStore(directory) { Log.e(TAG, it) },
        remote = remote,
        network = network,
        scope = scope,
        checksEveryTime = BuildConfig.DEBUG,
        log = { Log.i(TAG, it) },
    )

    /** The 場面 to show: what the app brought, with what has been downloaded. */
    val catalog: StateFlow<SceneCatalog> get() = library.catalog

    /** A file from before `resumeAt` counted its cursors along the 場面 the APK brings. */
    val progress = SceneProgressStore(File(context.filesDir, "scenes"), bundled = { bundled }) { Log.e(TAG, it) }

    /** What is being fetched, or went wrong. */
    val downloads: StateFlow<Map<SceneId, SceneDownload>> get() = library.downloads

    /** The pass on screen; see `SceneSessions`. */
    val sessions = SceneSessions(progress, report)

    private var player: MediaPlayer? = null

    private val playCount = MutableStateFlow(0)

    /** Goes up each time a line starts, whichever button asked for it. 跟讀 watches it to close its mic. */
    val plays: StateFlow<Int> get() = playCount

    private fun read(file: String): String = context.assets.open("scenes/$file").bufferedReader().use { it.readText() }

    /** Whether the app brought a clip of this name with these contents. Each is hashed once a process. */
    private fun hasAudio(name: String, sha256: String): Boolean {
        val hash = audioHashes[name] ?: runCatching {
            context.assets.open("scenes/audio/$name").use { SceneStore.sha256(it.readBytes()) }
        }.getOrNull()?.also { audioHashes[name] = it } ?: return false
        return hash == sha256
    }

    /** `onEnd` is called once the line has been heard to its end, or could not be; not when something else cut it off. */
    fun play(line: SpokenLine, scene: PracticeScene, rate: Float = 1f, onEnd: () -> Unit = {}) = playClip(line.audio, line.text, scene, rate, onEnd)

    fun play(response: SceneResponse, scene: PracticeScene) {
        val clip = response.clip ?: return
        playClip(clip.audio, response.text, scene)
    }

    /** A reply the traveller says, from its clip when there is one. */
    fun say(reply: StageReply, scene: PracticeScene) = playClip(reply.clip, reply.text, scene)

    fun stop() {
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        speech.stop()
    }

    /** A missing or unplayable clip is read by the device, in a voice from where the scene happens. */
    private fun playClip(file: String, fallback: String, scene: PracticeScene, rate: Float = 1f, onEnd: () -> Unit = {}) {
        stop()
        playCount.value += 1
        val destination = scene.destination
        // The 場面's own clip: downloaded with it, or else the one the app brought.
        val downloaded = scene.media.files[file]
        val started = runCatching {
            MediaPlayer().apply {
                if (downloaded != null) {
                    setDataSource(downloaded)
                } else {
                    context.assets.openFd("scenes/audio/$file").use { fd -> setDataSource(fd.fileDescriptor, fd.startOffset, fd.length) }
                }
                prepare()
                if (rate != 1f) playbackParams = PlaybackParams().setSpeed(rate)
                setOnCompletionListener { mp ->
                    mp.release()
                    if (player === mp) player = null
                    onEnd()
                }
                start()
            }
        }.onFailure { Log.w(TAG, "clip $file not played", it) }.getOrNull()
        if (started != null) {
            player = started
        } else {
            val (language, accent) = when (destination) {
                Destination.JAPAN -> TargetLanguage.JA to "jp"
                Destination.AUSTRALIA -> TargetLanguage.EN to "au"
            }
            scope.launch {
                speech.speak(fallback, language, accent)
                onEnd()
            }
        }
    }

    /** A stage image, as a URI Coil reads: downloaded with the 場面, or else under `assets/scenes/images`. */
    fun imageUri(name: String, media: SceneMedia): String {
        media.files[name]?.let { return "file://$it" }
        val file = imageFiles[name] ?: "$name.jpg"
        return "file:///android_asset/scenes/images/$file"
    }

    /** Whether [imageUri] has something to show: not before a published 場面 has been downloaded. */
    fun hasImage(name: String, media: SceneMedia): Boolean = name in media.files || name in imageFiles

    private val imageFiles: Map<String, String> by lazy {
        context.assets.list("scenes/images").orEmpty().associateBy { it.substringBeforeLast('.') }
    }

    companion object {
        private const val TAG = "Scenes"
    }
}
