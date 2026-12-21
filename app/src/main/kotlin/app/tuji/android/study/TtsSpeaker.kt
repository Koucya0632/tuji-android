package app.tuji.android.study

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.model.SpeechResult
import app.tuji.android.core.model.SpeechOwnership
import app.tuji.android.core.model.AudioTurn
import app.tuji.android.core.study.SynthesisVoice
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * The system text-to-speech engine, as [WordSpeaking].
 *
 * Started once for the process. Until the engine says it is ready, nothing can
 * be spoken and the button stays hidden — the same answer a word with no clip
 * got before this existed.
 */
internal interface SpeechEngine {
    interface Listener {
        fun done(id: String)
        fun error(id: String)
        fun error(id: String, code: Int)
        fun stopped(id: String)
    }
    fun listen(listener: Listener)
    fun available(language: TargetLanguage, accent: String): Boolean
    fun start(text: String, language: TargetLanguage, accent: String, rate: Float, id: String): Boolean
    fun stop()
}

private class AndroidSpeechEngine(context: Context) : SpeechEngine {
    @Volatile private var ready = false
    private val engine = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) Log.w("TujiTts", "text-to-speech unavailable: $status")
    }
    override fun listen(listener: SpeechEngine.Listener) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) = listener.done(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = listener.error(utteranceId)
            override fun onError(utteranceId: String, errorCode: Int) = listener.error(utteranceId, errorCode)
            override fun onStop(utteranceId: String, interrupted: Boolean) = listener.stopped(utteranceId)
        })
    }
    override fun available(language: TargetLanguage, accent: String): Boolean =
        ready && SynthesisVoice.supports(language, accent, engine.isLanguageAvailable(SynthesisVoice.locale(language, accent)))
    override fun start(text: String, language: TargetLanguage, accent: String, rate: Float, id: String): Boolean {
        val selected = engine.setLanguage(SynthesisVoice.locale(language, accent))
        if (!SynthesisVoice.supports(language, accent, selected)) return false
        engine.setSpeechRate(rate)
        return try { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS }
        finally { engine.setSpeechRate(1f) }
    }
    override fun stop() { engine.stop() }
}

class TtsSpeaker internal constructor(
    private val engine: SpeechEngine,
    private val post: (() -> Unit) -> Unit,
    private val isMain: () -> Boolean,
    val turns: AudioTurn = AudioTurn(),
) : WordSpeaking {
    constructor(context: Context, turns: AudioTurn = AudioTurn()) : this(
        AndroidSpeechEngine(context),
        { callback -> Handler(Looper.getMainLooper()).post(callback) },
        { Looper.myLooper() == Looper.getMainLooper() },
        turns,
    )

    private val ids = AtomicInteger(0)
    private val waiting = SpeechCompletions()
    private val ownership = SpeechOwnership()
    private val defaultOwner = SpeechOwnership.Owner()
    private val callbackLock = Any()
    private var starting = false
    private val duringStart = mutableListOf<Pair<String, SpeechResult>>()
    private fun engineResult(id: String, result: SpeechResult) {
        val defer = synchronized(callbackLock) {
            if (starting) { duringStart += id to result; true } else false
        }
        if (!defer) post { complete(id, result) }
    }
    private fun finishStart() {
        val pending = synchronized(callbackLock) {
            starting = false
            duringStart.toList().also { duringStart.clear() }
        }
        pending.forEach { (id, result) -> post { complete(id, result) } }
    }
    init {
        engine.listen(object : SpeechEngine.Listener {
            override fun done(id: String) = engineResult(id, SpeechResult.Finished)
            override fun error(id: String) = engineResult(id, SpeechResult.Failed)
            override fun error(id: String, code: Int) = engineResult(id, SpeechResult.Failed)
            override fun stopped(id: String) = engineResult(id, SpeechResult.Interrupted)
        })
    }

    override fun canSpeak(language: TargetLanguage): Boolean =
        canSpeak(language, "us")

    override fun canSpeak(language: TargetLanguage, accent: String): Boolean =
        engine.available(language, accent)

    private fun complete(id: String, result: SpeechResult) {
        ownership.complete(id)
        when (result) {
            SpeechResult.Finished -> waiting.done(id)
            SpeechResult.Failed -> waiting.error(id)
            SpeechResult.Interrupted -> waiting.stopped(id)
        }
    }

    override fun owned(): WordSpeaking = Handle(SpeechOwnership.Owner())

    private inner class Handle(private val owner: SpeechOwnership.Owner) : WordSpeaking {
        override fun owned(): WordSpeaking = Handle(SpeechOwnership.Owner())
        override fun canSpeak(language: TargetLanguage) = this@TtsSpeaker.canSpeak(language)
        override fun canSpeak(language: TargetLanguage, accent: String) = this@TtsSpeaker.canSpeak(language, accent)
        override suspend fun speak(text: String, language: TargetLanguage, accent: String) { onMain(owner, text, language, accent, 1f) }
        override suspend fun speak(text: String, language: TargetLanguage, accent: String, rate: Float) { onMain(owner, text, language, accent, rate) }
        override suspend fun speakResult(text: String, language: TargetLanguage, accent: String) = onMain(owner, text, language, accent, 1f)
        override fun stop() = stopOwned(owner)
    }

    override suspend fun speak(text: String, language: TargetLanguage, accent: String) { onMain(defaultOwner, text, language, accent, 1f) }

    override suspend fun speak(text: String, language: TargetLanguage, accent: String, rate: Float) { onMain(defaultOwner, text, language, accent, rate) }
    override suspend fun speakResult(text: String, language: TargetLanguage, accent: String) = onMain(defaultOwner, text, language, accent, 1f)

    private suspend fun onMain(owner: SpeechOwnership.Owner, text: String, language: TargetLanguage, accent: String, rate: Float) =
        withContext(Dispatchers.Main.immediate) { speakOwned(owner, text, language, accent, rate) }

    private suspend fun speakOwned(owner: SpeechOwnership.Owner, text: String, language: TargetLanguage, accent: String, rate: Float): SpeechResult {
        if (text.isBlank() || !canSpeak(language, accent)) return SpeechResult.Failed
        val turn = turns.claim()
        val id = "tuji-${ids.incrementAndGet()}"
        return suspendCancellableCoroutine { cont ->
            waiting.register(id) { result -> if (cont.isActive) cont.resume(result) }
            cont.invokeOnCancellation {
                waiting.cancel(id)
                post { cancelId(owner, id) }
            }
            turns.attach(turn) {
                cancelId(owner, id)
                post { waiting.stopped(id) }
            }
            val result = ownership.start(owner, id) { true }
            result.displaced?.let { id -> post { waiting.stopped(id) } }
            synchronized(callbackLock) { starting = true }
            val started = waiting.enqueue(id) { runCatching { if (!cont.isActive) false else {
                engine.start(text, language, accent, rate, id)
            } }.onFailure { Log.w(TAG, "text-to-speech enqueue failed", it) }.getOrDefault(false) }
            if (!started) {
                ownership.complete(id)
            }
            finishStart()
        }
    }

    override fun stop() {
        stopOwned(defaultOwner)
    }

    private fun stopOwned(owner: SpeechOwnership.Owner) {
        val id = ownership.currentId(owner) ?: return
        val stop = { cancelId(owner, id); post { waiting.stopped(id) }; Unit }
        if (isMain()) stop() else post(stop)
    }

    private fun cancelId(owner: SpeechOwnership.Owner, id: String) {
        var current = false
        ownership.cancel(owner, id) { current = true }
        if (current) engine.stop()
    }

    private companion object {
        const val TAG = "TujiTts"
    }
}
