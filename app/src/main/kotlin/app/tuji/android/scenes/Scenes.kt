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
) {
    private val speech by speech

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val library = SceneLibrary(
        bundle = SceneBundle(
            SceneCatalog.load(read = ::read) { id, error -> Log.e(TAG, "scene $id failed to load", error) },
            ::hasAudio,
        ),
        store = SceneStore(File(context.filesDir, "scene-packages")) { Log.e(TAG, it) },
        remote = remote,
        network = network,
        scope = scope,
        checksEveryTime = BuildConfig.DEBUG,
        log = { Log.i(TAG, it) },
    )

    /** The 場面 to show: what the app brought, with what has been downloaded. */
    val catalog: StateFlow<SceneCatalog> get() = library.catalog

    val progress = SceneProgressStore(File(context.filesDir, "scenes")) { Log.e(TAG, it) }

    /**
     * The pass on screen, kept here rather than in the composable so opening a
     * word from it and coming back finds the same 問句 in the same state. A new
     * scene or trip, or a finished pass, starts over.
     */
    private var active: Pair<String, ScenePracticeSession>? = null

    fun session(scene: PracticeScene, routeId: String?): ScenePracticeSession {
        val key = scene.id.raw + "|" + routeId
        active?.let { (k, s) -> if (k == key && s.phase.value !is ScenePracticeSession.Phase.Finished) return s }
        return ScenePracticeSession(scene, progress, scene.stage?.route(routeId)).also { active = key to it }
    }

    /** Leaving the practice screen on purpose (✕ or 完成) ends the pass. */
    fun endSession() {
        active = null
    }
    private var player: MediaPlayer? = null

    private fun read(file: String): String = context.assets.open("scenes/$file").bufferedReader().use { it.readText() }

    private val audioHashes = ConcurrentHashMap<String, String>()

    /** Whether the app brought a clip of this name with these contents. Each is hashed once a process. */
    private fun hasAudio(name: String, sha256: String): Boolean {
        val hash = audioHashes[name] ?: runCatching {
            context.assets.open("scenes/audio/$name").use { SceneStore.sha256(it.readBytes()) }
        }.getOrNull()?.also { audioHashes[name] = it } ?: return false
        return hash == sha256
    }

    fun play(line: SpokenLine, scene: PracticeScene, rate: Float = 1f) = playClip(line.audio, line.text, scene.destination, rate)

    fun play(response: SceneResponse, scene: PracticeScene) {
        val clip = response.clip ?: return
        playClip(clip.audio, response.text, scene.destination)
    }

    /** A reply the traveller says, from its clip when there is one. */
    fun say(reply: StageReply, scene: PracticeScene) = playClip(reply.clip, reply.text, scene.destination)

    fun stop() {
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
        speech.stop()
    }

    /** A missing or unplayable clip is read by the device, in a voice from where the scene happens. */
    private fun playClip(file: String, fallback: String, destination: Destination, rate: Float = 1f) {
        stop()
        val started = runCatching {
            context.assets.openFd("scenes/audio/$file").use { fd ->
                MediaPlayer().apply {
                    setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                    prepare()
                    if (rate != 1f) playbackParams = PlaybackParams().setSpeed(rate)
                    setOnCompletionListener { mp -> mp.release(); if (player === mp) player = null }
                    start()
                }
            }
        }.onFailure { Log.w(TAG, "clip $file not played", it) }.getOrNull()
        if (started != null) {
            player = started
        } else {
            val (language, accent) = when (destination) {
                Destination.JAPAN -> TargetLanguage.JA to "jp"
                Destination.AUSTRALIA -> TargetLanguage.EN to "au"
            }
            scope.launch { speech.speak(fallback, language, accent) }
        }
    }

    /** A stage image under `assets/scenes/images`, as a URI Coil reads. */
    fun imageUri(name: String): String {
        val file = imageFiles[name] ?: "$name.jpg"
        return "file:///android_asset/scenes/images/$file"
    }

    private val imageFiles: Map<String, String> by lazy {
        context.assets.list("scenes/images").orEmpty().associateBy { it.substringBeforeLast('.') }
    }

    companion object {
        private const val TAG = "Scenes"
    }
}
