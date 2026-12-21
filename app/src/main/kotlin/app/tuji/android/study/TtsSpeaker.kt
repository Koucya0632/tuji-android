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
class TtsSpeaker(context: Context, val turns: AudioTurn = AudioTurn()) : WordSpeaking {

    @Volatile private var ready = false
    private val ids = AtomicInteger(0)
    private val waiting = SpeechCompletions()
    private val ownership = SpeechOwnership()
    private val defaultOwner = SpeechOwnership.Owner()
    private val callbacks = Handler(Looper.getMainLooper())

    private val engine: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) Log.w(TAG, "text-to-speech unavailable: $status")
    }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) { callbacks.post { complete(utteranceId, SpeechResult.Finished) } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) { callbacks.post { complete(utteranceId, SpeechResult.Failed) } }
            override fun onError(utteranceId: String, errorCode: Int) { callbacks.post { complete(utteranceId, SpeechResult.Failed) } }
            override fun onStop(utteranceId: String, interrupted: Boolean) { callbacks.post { complete(utteranceId, SpeechResult.Interrupted) } }
        })
    }

    override fun canSpeak(language: TargetLanguage): Boolean =
        canSpeak(language, "us")

    override fun canSpeak(language: TargetLanguage, accent: String): Boolean =
        ready && SynthesisVoice.supports(language, accent, engine.isLanguageAvailable(SynthesisVoice.locale(language, accent)))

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
                callbacks.post { cancelId(owner, id) }
            }
            turns.attach(turn) {
                cancelId(owner, id)
                callbacks.post { waiting.stopped(id) }
            }
            val result = ownership.start(owner, id) { true }
            result.displaced?.let { id -> callbacks.post { waiting.stopped(id) } }
            val started = waiting.enqueue(id) { runCatching { if (!cont.isActive) false else {
                val selected = engine.setLanguage(SynthesisVoice.locale(language, accent))
                if (!SynthesisVoice.supports(language, accent, selected)) false else {
                    engine.setSpeechRate(rate)
                    try { engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS }
                    finally { engine.setSpeechRate(1f) }
                }
            } }.onFailure { Log.w(TAG, "text-to-speech enqueue failed", it) }.getOrDefault(false) }
            if (!started) {
                ownership.complete(id)
            }
        }
    }

    override fun stop() {
        stopOwned(defaultOwner)
    }

    private fun stopOwned(owner: SpeechOwnership.Owner) {
        val id = ownership.currentId(owner) ?: return
        val stop = { cancelId(owner, id); callbacks.post { waiting.stopped(id) }; Unit }
        if (Looper.myLooper() == Looper.getMainLooper()) stop() else callbacks.post(stop)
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
