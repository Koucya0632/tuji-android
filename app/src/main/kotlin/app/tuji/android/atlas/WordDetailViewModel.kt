package app.tuji.android.atlas

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tuji.android.core.model.ClipPlaying
import app.tuji.android.core.model.ClipPlayback
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.WordExample
import app.tuji.android.core.catalog.WordDetailContent
import app.tuji.android.core.model.LearningDirection
import app.tuji.android.core.model.WordDetail
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.model.SpeechResult
import app.tuji.android.core.study.SpokenVoice
import app.tuji.android.core.catalog.CardsSourceRules
import app.tuji.android.core.network.AtlasItemReading
import app.tuji.android.core.network.CatalogReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One entry, and its pronunciation.
 *
 * Two sources, one screen: the dictionary answers a bare id, and 自製圖鑑
 * answers an `atlas:`-prefixed one. The payloads are the **same shape** — the
 * server's own route says so — which is why a card the user photographed opens
 * the page they already know instead of a second one built to look like it.
 */
class WordDetailViewModel(
    private val catalog: CatalogReading,
    private val atlas: AtlasItemReading,
    audio: ClipPlaying,
    private val direction: LearningDirection,
    private val uiLang: String,
    /** The saved 發音口音, for [SpokenVoice]. */
    private val accent: String = "us",
    /** The system voice, for a word with no recording — iOS's fallback. */
    speech: WordSpeaking? = null,
    private val scope: CoroutineScope? = null,
    /** Read current settings and connectivity at each tap, without rebuilding this model. */
    private val currentAccent: () -> String = { accent },
    private val online: () -> Boolean = { true },
) : ViewModel() {
    private val speech = speech?.owned()
    private val audio = audio.owned()

    sealed interface State {
        data object Loading : State
        /**
         * Carries **nothing**.
         *
         * It used to carry the exception's message, and the screen printed it:
         * a custom card whose load timed out put
         * 「Transport failure: Socket timeout has expired [url=https://…]」
         * on screen, in English, with the server's address in it. That is a
         * sentence for a log. This project already wrote the rule down for the
         * sign-in screen — `AuthFailure` is an enum so that showing a server's
         * words to a user is *structurally* impossible — and this is the same
         * rule, one screen over. The message still goes to the log, where it
         * was always meant to go.
         */
        data object Failed : State
        data class Loaded(
            val word: WordDetail,
            val playing: Boolean = false,
            val playingExample: Int? = null,
            val audioFailed: Boolean = false,
        ) : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    private val work: CoroutineScope get() = scope ?: viewModelScope
    private var clip: Job? = null

    /** A rendered surface owns its callbacks. Revoked leases never become valid again. */
    inner class PlaybackLease internal constructor() {
        private var active = false
        private var closed = false
        fun activate() {
            if (closed || active) return
            currentLease?.close()
            active = true
            currentLease = this
        }
        fun play() { if (active) this@WordDetailViewModel.play() }
        fun playExample(example: WordExample, sentence: String, language: TargetLanguage, index: Int) {
            if (active) this@WordDetailViewModel.playExample(example, sentence, language, index)
        }
        fun close() {
            if (closed) return
            closed = true
            active = false
            if (currentLease === this) {
                currentLease = null
                stop()
            }
        }
    }
    private var currentLease: PlaybackLease? = null
    fun newPlayback(): PlaybackLease = PlaybackLease()

    fun load(id: String) {
        _state.value = State.Loading
        val custom = CardsSourceRules.customItemId(id)
        work.launch {
            // The custom route can take its time — it finishes a card that was
            // never finished, inline. That is why its endpoint is the slow one
            // and why nothing here races it.
            runCatching {
                if (custom != null) atlas.itemDetail(custom, uiLang)
                else catalog.word(id, uiLang, direction)
            }
                .onSuccess { _state.value = State.Loaded(it) }
                .onFailure {
                    Log.e(TAG, "word detail load failed: $id", it)
                    _state.value = State.Failed
                }
        }
    }

    /**
     * Play the word.
     *
     * The locale is the one being learned, not the device's: this is how the
     * *word* sounds, and a Japanese entry read in English is not a pronunciation
     * at all. Which of the two English recordings comes back is 設定 → 發音口音,
     * through [SpokenVoice].
     */
    fun play() {
        val loaded = _state.value as? State.Loaded ?: return
        val word = loaded.word
        val language = word.targetLanguage ?: direction.targetLanguage
        playValue(word.word, language, clipFor(word), null)
    }

    /** Availability is evaluated before playback; an unavailable recording can use a device voice. */
    fun canPlay(word: WordDetail): Boolean =
        canPlayValue(clipFor(word), word.targetLanguage ?: direction.targetLanguage)

    private fun clipFor(word: WordDetail): String? =
        SpokenVoice.clip(word.audioUrls, direction, currentAccent(), word.targetLanguage)

    fun canPlayExample(example: WordExample, sentence: String, language: TargetLanguage): Boolean {
        val word = (_state.value as? State.Loaded)?.word ?: return false
        if (example !in word.examples || WordDetailContent.exampleSentence(example, language) != sentence) return false
        // Legacy example URLs have no authenticated text/owner/bytes binding.
        return speech?.canSpeak(language, currentAccent()) == true
    }

    fun playExample(example: WordExample, sentence: String, language: TargetLanguage, index: Int) {
        val word = (_state.value as? State.Loaded)?.word ?: return
        val visible = WordDetailContent.examples(word, language)
        if (visible.getOrNull(index) != (example to sentence)) return
        // Preserve the existing synthesis-only behavior until a trusted media
        // contract can authenticate the source text and actual bytes.
        playValue(sentence, language, null, index)
    }

    private fun canPlayValue(url: String?, language: TargetLanguage): Boolean =
        (url != null && audio.canPlay(url, online())) || speech?.canSpeak(language, currentAccent()) == true

    private var playbackGeneration = 0L
    private fun playValue(text: String, language: TargetLanguage, url: String?, exampleIndex: Int?) {
        val accent = currentAccent()
        val useClip = url != null && audio.canPlay(url, online())
        if (!useClip && speech?.canSpeak(language, accent) != true) {
            (_state.value as? State.Loaded)?.let { _state.value = it.copy(audioFailed = true) }
            return
        }
        clip?.cancel()
        audio.stop()
        speech?.stop()
        val generation = ++playbackGeneration
        clip = work.launch {
            (_state.value as? State.Loaded)?.let {
                _state.value = it.copy(playing = exampleIndex == null, playingExample = exampleIndex, audioFailed = false)
            }
            try {
                // Failed may mean that audio already started. Do not synthesize after it.
                val failed = if (useClip) audio.play(url) == ClipPlayback.Failed else {
                      speech?.speakResult(text, language, accent) == SpeechResult.Failed
                }
                if (playbackGeneration == generation) (_state.value as? State.Loaded)?.let {
                    _state.value = it.copy(audioFailed = failed)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (playbackGeneration == generation) (_state.value as? State.Loaded)?.let {
                    _state.value = it.copy(audioFailed = true)
                }
            } finally {
                if (playbackGeneration == generation) (_state.value as? State.Loaded)?.let {
                    _state.value = it.copy(playing = false, playingExample = null)
                }
            }
        }
    }

    fun stop() {
        playbackGeneration++
        clip?.cancel()
        clip = null
        audio.stop()
        speech?.stop()
        (_state.value as? State.Loaded)?.let { _state.value = it.copy(playing = false, playingExample = null) }
    }

    override fun onCleared() {
        currentLease?.close()
        stop()
        super.onCleared()
    }

    private companion object {
        const val TAG = "TujiWord"
    }
}
