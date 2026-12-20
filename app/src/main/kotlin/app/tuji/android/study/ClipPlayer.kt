package app.tuji.android.study

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import app.tuji.android.core.model.ClipPlayback
import app.tuji.android.core.model.ClipPlaying
import app.tuji.android.core.model.SpeechOwnership
import app.tuji.android.core.model.AudioTurn
import app.tuji.android.core.model.ClipOwners
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * The real [ClipPlaying]: an on-disk clip cache and one [MediaPlayer].
 *
 * **The clip is downloaded before it is played, not streamed.** Streaming would
 * be less code, but then a clip is only ever available while online and 聽句
 * would vanish the moment the train enters a tunnel — while the answer outbox
 * next door exists precisely so the rest of 複習 keeps working there. A file on
 * disk plays on a plane.
 *
 * Nothing evicts the cache yet. The clips are a few tens of KB and a session
 * touches a handful; when that stops being true the fix is a size cap here, not
 * at the call site.
 */
class ClipPlayer(private val context: Context, private val turns: AudioTurn = AudioTurn()) : ClipPlaying {

    // `clips`, not `sentence-clips`: 圖鑑's pronunciation button caches here
    // too. No migration — the app has never shipped, so there is no device with
    // the old directory but the one this was written on.
    private val cacheDir = File(context.cacheDir, "clips").apply { mkdirs() }
    private data class Playing(val id: String, val player: MediaPlayer)
    private var player: Playing? = null // main thread only
    private val ownership = SpeechOwnership()
    private val defaultOwner = SpeechOwnership.Owner()
    private val ids = AtomicInteger(0)
    private val main = Handler(Looper.getMainLooper())
    private val waiting = ConcurrentHashMap<String, (ClipPlayback) -> Unit>()
    private val ownerTurns = ClipOwners()

    private fun claim(owner: SpeechOwnership.Owner): AudioTurn.Ticket = turns.claim().also { ownerTurns.begin(owner, it) }

    override fun owned(): ClipPlaying = Handle(SpeechOwnership.Owner())
    private inner class Handle(private val owner: SpeechOwnership.Owner) : ClipPlaying {
        override fun owned(): ClipPlaying = Handle(SpeechOwnership.Owner())
        override fun canPlay(url: String?, online: Boolean) = this@ClipPlayer.canPlay(url, online)
        override suspend fun play(url: String?, rate: Float) = playOwned(owner, url, rate)
        override suspend fun playOrFallback(url: String?, rate: Float, fallback: suspend () -> Unit) =
            playOrFallbackOwned(owner, url, rate, fallback)
        override fun stop() = stopOwned(owner)
    }

    override fun canPlay(url: String?, online: Boolean): Boolean {
        if (url.isNullOrBlank()) return false
        return cacheFile(url).exists() || online
    }

    override suspend fun play(url: String?, rate: Float): ClipPlayback = playOwned(defaultOwner, url, rate)

    override suspend fun playOrFallback(url: String?, rate: Float, fallback: suspend () -> Unit) =
        playOrFallbackOwned(defaultOwner, url, rate, fallback)

    private suspend fun playOrFallbackOwned(owner: SpeechOwnership.Owner, url: String?, rate: Float, fallback: suspend () -> Unit) = coroutineScope {
        val turn = withContext(Dispatchers.Main.immediate) { claim(owner) }
        if (playOwned(owner, url, rate, turn) == ClipPlayback.Failed) {
            val job = withContext(Dispatchers.Main.immediate) {
                if (!turns.isCurrent(turn)) null else {
                    turns.detach(turn)
                    launch(start = CoroutineStart.UNDISPATCHED) { fallback() }
                }
            }
            job?.join()
        }
    }

    private suspend fun playOwned(owner: SpeechOwnership.Owner, url: String?, rate: Float, existing: AudioTurn.Ticket? = null): ClipPlayback {
        val turn = existing ?: withContext(Dispatchers.Main.immediate) { claim(owner) }
        if (url.isNullOrBlank()) return ClipPlayback.Failed
        val id = "clip-${ids.incrementAndGet()}"
        val claim = withContext(Dispatchers.Main.immediate) {
            if (!turns.isCurrent(turn)) null else ownership.start(owner, id) { true }.also {
                ownerTurns.setId(owner, turn, id)
                turns.attach(turn) { ownership.cancel(owner, id) { }; release(id) }
            }
        } ?: return ClipPlayback.Interrupted
        claim.displaced?.let { displaced -> main.post { release(displaced) } }
        val file = try {
            withContext(Dispatchers.IO) { download(url) }
        } catch (e: CancellationException) {
            main.post { ownership.cancel(owner, id) { }; release(id) }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "clip download failed: $url", e)
            val current = ownership.ifCurrent(owner, id) { true } == true
            ownership.complete(id)
            return if (current) ClipPlayback.Failed else ClipPlayback.Interrupted
        }
        return try {
            withContext(Dispatchers.Main) { start(file, rate, owner, id, turn) }
        } catch (e: CancellationException) {
            main.post { ownership.cancel(owner, id) { }; release(id) }
            throw e
        }
    }

    override fun stop() = stopOwned(defaultOwner)

    private fun stopOwned(owner: SpeechOwnership.Owner) {
        val captured = ownerTurns.capture(owner) ?: return
        val stop = {
            val current = ownerTurns.take(owner, captured)
            if (current != null) {
                turns.invalidate(current.ticket)
                current.id?.let { ownership.cancel(owner, it) { }; release(it) }
            }
            Unit
        }
        if (Looper.myLooper() == Looper.getMainLooper()) stop() else main.post(stop)
    }

    /** Runs on main. A delayed cleanup can release only the player it owns. */
    private fun release(id: String, outcome: ClipPlayback = ClipPlayback.Interrupted) {
        val old = player?.takeIf { it.id == id }
        if (old != null) {
            player = null
            runCatching { old.player.stop() }
            old.player.release()
        }
        main.post { waiting.remove(id)?.invoke(outcome) }
    }

    /** Returns the cached file, fetching it first if this is the first ask. */
    private fun download(url: String): File {
        val target = cacheFile(url)
        if (target.exists() && target.length() > 0) return target

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        try {
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            // Into a temp file and then renamed: an interrupted download must
            // not leave a truncated file that `canPlay` will happily report as
            // cached forever after.
            val partial = File(target.path + ".part")
            connection.inputStream.use { input ->
                partial.outputStream().use { output -> input.copyTo(output) }
            }
            check(partial.renameTo(target)) { "could not place ${target.name}" }
        } finally {
            connection.disconnect()
        }
        return target
    }

    private suspend fun start(file: File, rate: Float, owner: SpeechOwnership.Owner, id: String, turn: AudioTurn.Ticket): ClipPlayback =
        suspendCancellableCoroutine { cont ->
            waiting[id] = { outcome -> if (cont.isActive) cont.resume(outcome) }
            cont.invokeOnCancellation {
                main.post { ownership.cancel(owner, id) { }; release(id) }
            }
            if (turns.ifCurrent(turn) { ownership.ifCurrent(owner, id) { true } } != true || !cont.isActive) {
                waiting.remove(id)?.invoke(ClipPlayback.Interrupted)
                return@suspendCancellableCoroutine
            }
            val mp = try { MediaPlayer() } catch (e: Exception) {
                ownership.complete(id)
                waiting.remove(id)?.invoke(ClipPlayback.Failed)
                return@suspendCancellableCoroutine
            }
            try {
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                mp.setDataSource(file.path)
                mp.setOnCompletionListener { main.post { finish(owner, id, ClipPlayback.Finished) } }
                mp.setOnErrorListener { _, what, extra ->
                    Log.w(TAG, "playback error what=$what extra=$extra")
                    main.post { finish(owner, id, ClipPlayback.Failed) }
                    true
                }
                mp.prepare()
                if (rate != 1f) runCatching { mp.playbackParams = mp.playbackParams.setSpeed(rate) }
                val started = if (turns.isCurrent(turn) && ownership.ifCurrent(owner, id) { true } == true && cont.isActive) {
                    player?.id?.let(::release)
                    player = Playing(id, mp)
                    mp.start()
                    true
                } else false
                if (!started) {
                    mp.release()
                    waiting.remove(id)?.invoke(ClipPlayback.Interrupted)
                }
            } catch (e: Exception) {
                Log.w(TAG, "could not start ${file.name}", e)
                val outcome = if (ownership.ifCurrent(owner, id) { true } == true) ClipPlayback.Failed else ClipPlayback.Interrupted
                if (player?.player === mp) release(id, outcome) else { mp.release(); waiting.remove(id)?.invoke(outcome) }
                ownership.complete(id)
            }
        }

    private fun finish(owner: SpeechOwnership.Owner, id: String, outcome: ClipPlayback) {
        val current = ownership.ifCurrent(owner, id) { ownership.complete(id); true } == true
        val old = player?.takeIf { it.id == id }
        if (old != null) { player = null; old.player.release() }
        waiting.remove(id)?.invoke(if (current) outcome else ClipPlayback.Interrupted)
    }

    private fun cacheFile(url: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(cacheDir, digest.joinToString("") { "%02x".format(it) }.take(32) + ".mp3")
    }

    private companion object {
        const val TAG = "ClipPlayer"
    }
}

/**
 * Whether the device currently has usable internet.
 *
 * Asked per card rather than held, because it moves: freezing it when the queue
 * loaded would decide a whole session's questions against the network as it was
 * a minute ago.
 */
fun Context.isOnline(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
