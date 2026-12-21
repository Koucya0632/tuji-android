package app.tuji.android.scenes

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.tuji.android.BuildConfig
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.scenes.AttemptLease
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.PlaybackGeneration
import app.tuji.android.core.scenes.SceneBundle
import app.tuji.android.core.scenes.SceneDownload
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.SceneSessions
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.core.scenes.SceneLibrary
import app.tuji.android.core.scenes.SceneNetwork
import app.tuji.android.core.scenes.SceneProgressStore
import app.tuji.android.core.scenes.SceneRemote
import app.tuji.android.core.scenes.SceneStore
import app.tuji.android.core.scenes.SceneResponse
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.core.scenes.StageReply
import app.tuji.android.study.TtsSpeaker
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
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
    /** Where downloaded 場面 go. Only the debug demo puts them anywhere else. */
    directory: File = File(context.filesDir, "scene-packages"),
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
    val sessions = SceneSessions(progress)

    private val main = Handler(Looper.getMainLooper())
    private val generations = PlaybackGeneration<Audio>()
    private var playback: Playing? = null
    private data class Playing(val ticket: PlaybackGeneration.Ticket<Audio>, val turn: app.tuji.android.core.model.AudioTurn.Ticket, val owner: Audio, var player: MediaPlayer? = null, var job: Job? = null)

    /** One view's playback; closing an old view cannot stop a newer view. Main thread only. */
    inner class Audio internal constructor(expectedOwner: String?) {
        internal val voice by lazy { speech.owned() }
        internal val lifetime = progress.leaseForOwner(expectedOwner)
        private var closed = false
        init { lifetime.onInvalidated { main.post { if (playback?.owner === this) stopCurrent() } } }
        fun play(line: SpokenLine, scene: PracticeScene, rate: Float = 1f, lease: AttemptLease? = null) =
            playClip(this, line.audio, line.text, scene, rate, lease)
        fun play(response: SceneResponse, scene: PracticeScene, lease: AttemptLease? = null) {
            response.clip?.let { playClip(this, it.audio, response.text, scene, lease = lease) }
        }
        fun say(reply: StageReply, scene: PracticeScene, lease: AttemptLease? = null) =
            playClip(this, reply.clip, reply.text, scene, lease = lease)
        fun close() {
            check(Looper.myLooper() == Looper.getMainLooper())
            closed = true; lifetime.invalidate(); if (playback?.owner === this) stopCurrent()
        }
        internal fun isOpen() = !closed
    }
    fun audio(expectedOwner: String?): Audio = Audio(expectedOwner)

    private fun stopCurrent() {
        val old = playback ?: return
        playback = null
        generations.end(old.ticket)
        speech.turns.invalidate(old.turn)
        old.job?.cancel()
        old.owner.voice.stop()
        old.player?.let { runCatching { it.stop() }; it.release() }
    }

    private fun read(file: String): String = context.assets.open("scenes/$file").bufferedReader().use { it.readText() }

    private fun hasAudio(name: String, sha256: String): Boolean {
        val hash = audioHashes[name] ?: runCatching {
            context.assets.open("scenes/audio/$name").use { SceneStore.sha256(it.readBytes()) }
        }.getOrNull()?.also { audioHashes[name] = it } ?: return false
        return hash == sha256
    }

    /** Prepare outside the lease, then atomically check its validity before starting. */
    private fun playClip(owner: Audio, file: String, fallback: String, scene: PracticeScene, rate: Float = 1f, lease: AttemptLease? = null) {
        check(Looper.myLooper() == Looper.getMainLooper())
        fun <T> commit(block: () -> T): T? = owner.lifetime.ifValid {
            if (lease == null) block() else lease.ifValid(block)
        }
        var turn: app.tuji.android.core.model.AudioTurn.Ticket? = null
        val current = commit {
            if (!owner.isOpen()) return@commit null
            turn = speech.turns.claim()
            stopCurrent()
            Playing(generations.begin(owner), requireNotNull(turn), owner).also {
                playback = it
                speech.turns.attach(it.turn) { if (generations.isCurrent(it.ticket)) stopCurrent() }
            }
        } ?: return
        lease?.onInvalidated { main.post { if (generations.isCurrent(current.ticket)) stopCurrent() } }
        val downloaded = scene.media.files[file]
        val candidate = runCatching { MediaPlayer() }.getOrNull()
        val prepared = runCatching {
            val player = requireNotNull(candidate)
            if (downloaded != null) player.setDataSource(downloaded)
            else context.assets.openFd("scenes/audio/$file").use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            player.prepare()
            if (rate != 1f) player.playbackParams = PlaybackParams().setSpeed(rate)
        }.onFailure { Log.w(TAG, "clip $file not played", it) }.isSuccess
        val started = commit {
            if (!speech.turns.isCurrent(requireNotNull(turn)) || !generations.isCurrent(current.ticket) || !owner.isOpen()) return@commit false
            if (prepared && candidate != null) {
                current.player = candidate
                candidate.setOnCompletionListener { mp ->
                    if (current.player === mp) {
                        if (generations.end(current.ticket)) playback = null
                        current.player = null
                        mp.release()
                    }
                }
                runCatching { candidate.start() }.isSuccess
            } else false
        } ?: false
        if (started) return
        if (current.player === candidate) current.player = null
        candidate?.release()
        commit {
            if (!speech.turns.isCurrent(requireNotNull(turn)) || !generations.isCurrent(current.ticket) || !owner.isOpen()) return@commit
            speech.turns.detach(requireNotNull(turn))
            val (language, accent) = when (scene.destination) {
                Destination.JAPAN -> TargetLanguage.JA to "jp"
                Destination.AUSTRALIA -> TargetLanguage.EN to "au"
            }
            current.job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                owner.voice.speak(fallback, language, accent, rate)
            }
        }
    }

    /** A stage image, as a URI Coil reads: downloaded with the 場面, or else under `assets/scenes/images`. */
    fun imageUri(name: String, media: SceneMedia): String {
        media.files[name]?.let { return "file://$it" }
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
