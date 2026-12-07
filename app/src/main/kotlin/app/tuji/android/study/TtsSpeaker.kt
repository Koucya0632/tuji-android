package app.tuji.android.study

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.study.SynthesisVoice
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * The system text-to-speech engine, as [WordSpeaking].
 *
 * Started once for the process. Until the engine says it is ready, nothing can
 * be spoken and the button stays hidden — the same answer a word with no clip
 * got before this existed.
 */
class TtsSpeaker(context: Context) : WordSpeaking {

    @Volatile private var ready = false
    private val ids = AtomicInteger(0)
    private val waiting = ConcurrentHashMap<String, () -> Unit>()

    private val engine: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) Log.w(TAG, "text-to-speech unavailable: $status")
    }.apply {
        setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit
            override fun onDone(utteranceId: String) { waiting.remove(utteranceId)?.invoke() }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) { waiting.remove(utteranceId)?.invoke() }
            override fun onStop(utteranceId: String, interrupted: Boolean) { waiting.remove(utteranceId)?.invoke() }
        })
    }

    override fun canSpeak(language: TargetLanguage): Boolean =
        canSpeak(language, "us")

    override fun canSpeak(language: TargetLanguage, accent: String): Boolean =
        ready && SynthesisVoice.supports(language, accent, engine.isLanguageAvailable(SynthesisVoice.locale(language, accent)))

    override suspend fun speak(text: String, language: TargetLanguage, accent: String) {
        if (text.isBlank() || !canSpeak(language, accent)) return
        val selected = engine.setLanguage(SynthesisVoice.locale(language, accent))
        if (!SynthesisVoice.supports(language, accent, selected)) return
        val id = "tuji-${ids.incrementAndGet()}"
        suspendCancellableCoroutine { cont ->
            waiting[id] = { if (cont.isActive) cont.resume(Unit) }
            cont.invokeOnCancellation {
                waiting.remove(id)
                engine.stop()
            }
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
                waiting.remove(id)
                cont.resume(Unit)
            }
        }
    }

    /** The rate goes with the utterance when it is queued; later ones are back at normal speed. */
    override suspend fun speak(text: String, language: TargetLanguage, accent: String, rate: Float) {
        engine.setSpeechRate(rate)
        try {
            speak(text, language, accent)
        } finally {
            engine.setSpeechRate(1f)
        }
    }

    override fun stop() {
        engine.stop()
    }

    private companion object {
        const val TAG = "TujiTts"
    }
}
