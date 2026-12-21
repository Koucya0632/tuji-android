package app.tuji.android.study

import app.tuji.android.core.model.SpeechResult
import java.util.concurrent.ConcurrentHashMap

/** One terminal result per utterance, even when an engine sends late callbacks. */
internal class SpeechCompletions {
    private val waiting = ConcurrentHashMap<String, (SpeechResult) -> Unit>()
    fun register(id: String, callback: (SpeechResult) -> Unit) { waiting[id] = callback }
    fun cancel(id: String) { waiting.remove(id) }
    fun done(id: String) = finish(id, SpeechResult.Finished)
    fun error(id: String) = finish(id, SpeechResult.Failed)
    fun stopped(id: String) = finish(id, SpeechResult.Interrupted)
    fun enqueue(id: String, start: () -> Boolean): Boolean {
        val started = start()
        if (!started) error(id)
        return started
    }
    private fun finish(id: String, result: SpeechResult) { waiting.remove(id)?.invoke(result) }
}
