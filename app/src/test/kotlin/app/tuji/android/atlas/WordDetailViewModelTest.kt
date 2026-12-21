package app.tuji.android.atlas

import app.tuji.android.core.model.CategoriesResponse
import app.tuji.android.core.model.ClipPlayback
import app.tuji.android.core.model.ClipPlaying
import app.tuji.android.core.model.LearningDirection
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.WordDetail
import app.tuji.android.core.model.WordExample
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.model.WordsListResponse
import app.tuji.android.core.network.AtlasItemReading
import app.tuji.android.core.network.CatalogReading
import app.tuji.android.core.network.TujiJson
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The pronunciation button's fallback: iOS's `SpeechService` when a word has no clip. */
@OptIn(ExperimentalCoroutinesApi::class)
class WordDetailViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private class Catalog(val word: WordDetail) : CatalogReading {
        override suspend fun words(lang: String, learning: LearningDirection) = WordsListResponse(words = emptyList())
        override suspend fun word(id: String, lang: String, learning: LearningDirection) = word
        override suspend fun categories(lang: String, learning: LearningDirection) = CategoriesResponse()
    }

    private class Player : ClipPlaying {
        val played = mutableListOf<String?>()
        var cached = false
        var result = ClipPlayback.Finished
        var throwOnPlay = false
        override fun canPlay(url: String?, online: Boolean) = url != null && (online || cached)
        override suspend fun play(url: String?, rate: Float): ClipPlayback { played += url; if (throwOnPlay) error("synthetic failure"); return result }
        override fun stop() = Unit
    }

    private class Voice(val languages: Set<TargetLanguage>, val australianAvailable: Boolean = true) : WordSpeaking {
        val spoken = mutableListOf<Triple<String, TargetLanguage, String>>()
        override fun canSpeak(language: TargetLanguage) = language in languages
        override fun canSpeak(language: TargetLanguage, accent: String) =
            canSpeak(language) && (language != TargetLanguage.EN || accent != "au" || australianAvailable)
        override suspend fun speak(text: String, language: TargetLanguage, accent: String) { spoken += Triple(text, language, accent) }
        override fun stop() = Unit
    }

    private fun vm(word: WordDetail, player: Player, voice: WordSpeaking?, accent: String = "uk", currentAccent: () -> String = { accent }, online: () -> Boolean = { true }) = WordDetailViewModel(
        catalog = Catalog(word),
        atlas = object : AtlasItemReading { override suspend fun itemDetail(itemId: String, lang: String) = word },
        audio = player,
        direction = LearningDirection.ZH_JA,
        uiLang = "zh-Hant",
        accent = accent,
        speech = voice,
        scope = TestScope(dispatcher),
        currentAccent = currentAccent,
        online = online,
    )

    private val noClip = WordDetail(id = "atlas:1", word = "アニメーション", targetLanguage = TargetLanguage.JA)

    @Test fun `failed synthesis reports failure and revoked surface cannot restart`() = runTest(dispatcher) {
        val calls = mutableListOf<String>()
        val voice = object : WordSpeaking {
            override fun canSpeak(language: TargetLanguage) = true
            override suspend fun speak(text: String, language: TargetLanguage, accent: String) = Unit
            override suspend fun speakResult(text: String, language: TargetLanguage, accent: String): app.tuji.android.core.model.SpeechResult {
                calls += text
                return app.tuji.android.core.model.SpeechResult.Failed
            }
            override fun stop() = Unit
        }
        val vm = vm(noClip, Player(), voice)
        vm.load(noClip.id); advanceUntilIdle()
        val old = vm.newPlayback().also { it.activate() }
        old.play(); advanceUntilIdle()
        assertTrue((vm.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        old.close()
        old.play(); advanceUntilIdle()
        assertEquals(1, calls.size)
        val fresh = vm.newPlayback().also { it.activate() }
        old.play(); fresh.play(); advanceUntilIdle()
        assertEquals(2, calls.size)
        old.close(); fresh.play(); advanceUntilIdle()
        assertEquals(3, calls.size)
        fresh.close()
    }

    @Test fun `old example callbacks and late failure cannot affect a reopened surface`() = runTest(dispatcher) {
        val pending = kotlinx.coroutines.CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val voice = object : WordSpeaking {
            override fun canSpeak(language: TargetLanguage) = true
            override suspend fun speak(text: String, language: TargetLanguage, accent: String) = Unit
            override suspend fun speakResult(text: String, language: TargetLanguage, accent: String): app.tuji.android.core.model.SpeechResult {
                calls += text
                val first = calls.size == 1
                if (first) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { pending.await() }
                return if (first) app.tuji.android.core.model.SpeechResult.Failed else app.tuji.android.core.model.SpeechResult.Finished
            }
            override fun stop() = Unit
        }
        val example = WordExample(target = "First.", en = "First.")
        val word = WordDetail(id = "break", word = "break", targetLanguage = TargetLanguage.EN, examples = listOf(example))
        val vm = vm(word, Player(), voice)
        vm.load(word.id); advanceUntilIdle()
        val old = vm.newPlayback().also { it.activate() }
        old.playExample(example, "First.", TargetLanguage.EN, 0); runCurrent()
        old.close()
        val fresh = vm.newPlayback().also { it.activate() }
        old.playExample(example, "First.", TargetLanguage.EN, 0)
        fresh.playExample(example, "First.", TargetLanguage.EN, 0); runCurrent()
        pending.complete(Unit); advanceUntilIdle()
        assertEquals(listOf("First.", "First."), calls)
        assertFalse((vm.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        fresh.close()
    }

    @Test fun `old VM disposal never stops the newer VM speech owner`() = runTest(dispatcher) {
        val engine = object : app.tuji.android.study.SpeechEngine {
            lateinit var listener: app.tuji.android.study.SpeechEngine.Listener
            val ids = mutableListOf<String>()
            var stops = 0
            override fun listen(listener: app.tuji.android.study.SpeechEngine.Listener) { this.listener = listener }
            override fun available(language: TargetLanguage, accent: String) = true
            override fun start(text: String, language: TargetLanguage, accent: String, rate: Float, id: String): Boolean {
                ids += id
                return true
            }
            override fun stop() { stops++ }
        }
        val speaker = app.tuji.android.study.TtsSpeaker(engine, { it() }, { true })
        val first = vm(noClip, Player(), speaker)
        val second = vm(noClip, Player(), speaker)
        first.load(noClip.id); second.load(noClip.id); advanceUntilIdle()
        val old = first.newPlayback().also { it.activate() }
        val fresh = second.newPlayback().also { it.activate() }
        old.play(); runCurrent()
        val oldId = engine.ids.last()
        fresh.play(); runCurrent()
        val newId = engine.ids.last()
        val count = engine.stops
        old.close(); old.play(); engine.listener.error(oldId); runCurrent()
        assertEquals(count, engine.stops)
        assertEquals(2, engine.ids.size)
        assertTrue((second.state.value as WordDetailViewModel.State.Loaded).playing)
        engine.listener.done(newId); runCurrent()
        assertFalse((second.state.value as WordDetailViewModel.State.Loaded).playing)
        assertFalse((second.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        fresh.close()
    }

    @Test fun `a word with no recording is read by the system voice in its own language`() = runTest(dispatcher) {
        val player = Player()
        val voice = Voice(setOf(TargetLanguage.JA))
        val vm = vm(noClip, player, voice)
        vm.load(noClip.id); advanceUntilIdle()
        assertTrue(vm.canPlay(noClip))
        vm.play(); advanceUntilIdle()
        assertEquals(listOf(Triple("アニメーション", TargetLanguage.JA, "uk")), voice.spoken)
        assertTrue(player.played.isEmpty())
    }

    @Test fun `a recording always wins over the voice`() = runTest(dispatcher) {
        val clip = noClip.copy(audioUrls = mapOf("ja-JP" to "https://clip/ja.mp3"))
        val player = Player()
        val voice = Voice(setOf(TargetLanguage.JA))
        val vm = vm(clip, player, voice)
        vm.load(clip.id); advanceUntilIdle()
        vm.play(); advanceUntilIdle()
        assertEquals(1, player.played.size)
        assertTrue(voice.spoken.isEmpty())
    }

    /** No voice installed for the language is the same answer as before: no button. */
    @Test fun `no clip and no voice for the language means no button`() = runTest(dispatcher) {
        val vm = vm(noClip, Player(), Voice(setOf(TargetLanguage.EN)))
        vm.load(noClip.id); advanceUntilIdle()
        assertFalse(vm.canPlay(noClip))
    }

    @Test fun `missing Australian clip uses Australian synthesis and never plays another accent`() = runTest(dispatcher) {
        val word = WordDetail(id = "mug", word = "mug", targetLanguage = TargetLanguage.EN, audioUrls = mapOf("en-US" to "https://clip/us.mp3"))
        val player = Player()
        val voice = Voice(setOf(TargetLanguage.EN))
        val vm = vm(word, player, voice, accent = "au")
        vm.load(word.id); advanceUntilIdle()
        assertTrue(vm.canPlay(word))
        vm.play(); advanceUntilIdle()
        assertEquals(listOf(Triple("mug", TargetLanguage.EN, "au")), voice.spoken)
        assertTrue(player.played.isEmpty())
    }

    @Test fun `missing Australian clip and Australian voice offers no false playback`() = runTest(dispatcher) {
        val word = WordDetail(id = "mug", word = "mug", targetLanguage = TargetLanguage.EN, audioUrls = mapOf("en-US" to "https://clip/us.mp3"))
        val player = Player()
        val voice = Voice(setOf(TargetLanguage.EN), australianAvailable = false)
        val vm = vm(word, player, voice, accent = "au")
        vm.load(word.id); advanceUntilIdle()
        assertFalse(vm.canPlay(word))
        vm.play(); advanceUntilIdle()
        assertTrue(player.played.isEmpty())
        assertTrue(voice.spoken.isEmpty())
    }

    @Test fun `accent changes on the same model affect headword and each example`() = runTest(dispatcher) {
        val ex0 = WordExample(target = "First.", en = "First.", audioUrls = mapOf("en-US" to "us-first", "en-AU" to "au-first"))
        val ex1 = WordExample(target = "Second.", en = "Second.", audioUrls = mapOf("en-US" to "us-second", "en-AU" to "au-second"))
        val word = WordDetail(id = "break", word = "break", targetLanguage = TargetLanguage.EN,
            audioUrls = mapOf("en-US" to "us-word", "en-AU" to "au-word"), examples = listOf(ex0, ex1))
        var accent = "us"; val player = Player(); val voice = Voice(setOf(TargetLanguage.EN))
        val vm = vm(word, player, voice, currentAccent = { accent })
        vm.load(word.id); advanceUntilIdle()
        vm.play(); advanceUntilIdle(); vm.playExample(ex0, "First.", TargetLanguage.EN, 0); advanceUntilIdle()
        accent = "au"
        vm.play(); advanceUntilIdle(); vm.playExample(ex1, "Second.", TargetLanguage.EN, 1); advanceUntilIdle()
        assertEquals(listOf("us-word", "au-word"), player.played)
        assertEquals(listOf(Triple("First.", TargetLanguage.EN, "us"), Triple("Second.", TargetLanguage.EN, "au")), voice.spoken)
    }

    @Test fun `offline uncached and absent AU clips use only AU synthesis before playing`() = runTest(dispatcher) {
        val ex = WordExample(target = "First.", en = "First.", audioUrls = mapOf("en-US" to "us-first", "en-AU" to "au-first"))
        val word = WordDetail(id = "break", word = "break", targetLanguage = TargetLanguage.EN,
            audioUrls = mapOf("en-US" to "us-word", "en-AU" to "au-word"), examples = listOf(ex))
        val player = Player(); val voice = Voice(setOf(TargetLanguage.EN))
        val vm = vm(word, player, voice, accent = "au", online = { false })
        vm.load(word.id); advanceUntilIdle(); vm.play(); advanceUntilIdle()
        vm.playExample(ex, "First.", TargetLanguage.EN, 0); advanceUntilIdle()
        assertTrue(player.played.isEmpty())
        assertEquals(listOf(Triple("break", TargetLanguage.EN, "au"), Triple("First.", TargetLanguage.EN, "au")), voice.spoken)
        player.cached = true; vm.playExample(ex, "First.", TargetLanguage.EN, 0); advanceUntilIdle()
        assertTrue(player.played.isEmpty())
        assertEquals(3, voice.spoken.size)
    }

    @Test fun `failed or interrupted recording never automatically repeats as synthesis`() = runTest(dispatcher) {
        val ex = WordExample(target = "First.", en = "First.", audioUrls = mapOf("en-AU" to "au-first"))
        val word = WordDetail(id = "break", word = "break", targetLanguage = TargetLanguage.EN,
            audioUrls = mapOf("en-AU" to "au-word"), examples = listOf(ex))
        val player = Player(); val voice = Voice(setOf(TargetLanguage.EN)); val vm = vm(word, player, voice, accent = "au")
        vm.load(word.id); advanceUntilIdle(); player.result = ClipPlayback.Failed
        vm.play(); advanceUntilIdle(); assertTrue((vm.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        vm.playExample(ex, "First.", TargetLanguage.EN, 0); advanceUntilIdle()
        assertFalse((vm.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        player.result = ClipPlayback.Interrupted; vm.play(); advanceUntilIdle()
        assertFalse((vm.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        assertEquals(listOf("au-word", "au-word"), player.played)
        assertEquals(listOf(Triple("First.", TargetLanguage.EN, "au")), voice.spoken)
    }

    @Test fun `AU never substitutes US example and unbound fallback text never uses target clip`() = runTest(dispatcher) {
        val ex = WordExample(target = "First.", en = "First.", audioUrls = mapOf("en-US" to "us-first"))
        val fallback = WordExample(en = "Fallback.", audioUrls = mapOf("en-AU" to "unbound"))
        val word = WordDetail(id = "x", word = "x", targetLanguage = TargetLanguage.EN, examples = listOf(ex, fallback))
        val player = Player(); val voice = Voice(setOf(TargetLanguage.EN)); val vm = vm(word, player, voice, accent = "au")
        vm.load(word.id); advanceUntilIdle(); vm.playExample(ex, "First.", TargetLanguage.EN, 0); advanceUntilIdle()
        vm.playExample(fallback, "Fallback.", TargetLanguage.EN, 1); advanceUntilIdle()
        assertTrue(player.played.isEmpty()); assertEquals(listOf(Triple("First.",TargetLanguage.EN,"au"),Triple("Fallback.",TargetLanguage.EN,"au")),voice.spoken)
    }

    @Test fun `exception after requesting clip reports failure without repeating it`() = runTest(dispatcher) {
        val word = WordDetail(id = "x", word = "x", targetLanguage = TargetLanguage.EN, audioUrls = mapOf("en-AU" to "au-word"))
        val player = Player().apply { throwOnPlay = true }; val voice = Voice(setOf(TargetLanguage.EN))
        val vm = vm(word, player, voice, accent = "au"); vm.load(word.id); advanceUntilIdle()
        vm.play(); advanceUntilIdle()
        assertTrue((vm.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        assertEquals(listOf("au-word"), player.played); assertTrue(voice.spoken.isEmpty())
    }

    @Test fun `offline unavailable without AU device voice reports no playback on stale tap`() = runTest(dispatcher) {
        val word = WordDetail(id = "x", word = "x", targetLanguage = TargetLanguage.EN, audioUrls = mapOf("en-AU" to "au-word"))
        val player = Player(); val voice = Voice(setOf(TargetLanguage.EN), australianAvailable = false)
        val vm = vm(word, player, voice, accent = "au", online = { false }); vm.load(word.id); advanceUntilIdle()
        assertFalse(vm.canPlay(word)); vm.play(); advanceUntilIdle()
        assertTrue((vm.state.value as WordDetailViewModel.State.Loaded).audioFailed)
        assertTrue(player.played.isEmpty()); assertTrue(voice.spoken.isEmpty())
    }

    @Test fun `leaving while clip is pending cancels it and clears its UI state`() = runTest(dispatcher) {
        var stopped = false
        val player = object : ClipPlaying {
            override fun canPlay(url: String?, online: Boolean) = url != null
            override suspend fun play(url: String?, rate: Float): ClipPlayback = awaitCancellation()
            override fun stop() { stopped = true }
        }
        val word = WordDetail(id = "x", word = "x", targetLanguage = TargetLanguage.EN, audioUrls = mapOf("en-AU" to "au-word"))
        val voice = Voice(setOf(TargetLanguage.EN))
        val vm = WordDetailViewModel(catalog = Catalog(word), atlas = object : AtlasItemReading {
            override suspend fun itemDetail(itemId: String, lang: String) = word
        }, audio = player, direction = LearningDirection.ZH_EN, uiLang = "zh-Hant", accent = "au", speech = voice, scope = TestScope(dispatcher))
        vm.load(word.id); advanceUntilIdle(); vm.play(); runCurrent()
        assertTrue((vm.state.value as WordDetailViewModel.State.Loaded).playing)
        stopped = false; vm.stop(); runCurrent()
        assertTrue(stopped); assertFalse((vm.state.value as WordDetailViewModel.State.Loaded).playing); assertTrue(voice.spoken.isEmpty())
    }

    @Test fun `decoded Japanese examples reject reordered owners and synthesize without trusting URLs`() = runTest(dispatcher) {
        val word = TujiJson.decodeFromString<WordDetail>("""{
          "id":"mizu","word":"水","targetLanguage":"ja","audioUrls":{"ja-JP":"word-ja"},
          "examples":[
            {"target":"水を飲みます。","en":"","translations":{"ja":"水を飲みます。"},"sortOrder":0,"audioUrls":{"ja-JP":"first-ja","en-US":"first-en"}},
            {"target":"水をください。","en":"","translations":{"ja":"水をください。"},"sortOrder":1,"audioUrls":{"ja-JP":"second-ja","en-US":"second-en"}}
          ]}""")
        val first = word.examples[0]; val second = word.examples[1]
        val player = Player(); val voice = Voice(setOf(TargetLanguage.JA)); val vm = vm(word, player, voice, accent = "au")
        vm.load(word.id); advanceUntilIdle()
        vm.playExample(first, "水を飲みます。", TargetLanguage.JA, 0); advanceUntilIdle()
        vm.playExample(second, "水をください。", TargetLanguage.JA, 1); advanceUntilIdle()
        // An example paired with the other slot must never start either recording.
        vm.playExample(first, "水を飲みます。", TargetLanguage.JA, 1); advanceUntilIdle()
        assertTrue(player.played.isEmpty())
        assertEquals(listOf(Triple("水を飲みます。", TargetLanguage.JA, "au"), Triple("水をください。", TargetLanguage.JA, "au")), voice.spoken)

        val reordered = word.copy(examples = listOf(second, first))
        val reorderedPlayer = Player(); val reorderedVm = vm(reordered, reorderedPlayer, voice, accent = "us")
        reorderedVm.load(reordered.id); advanceUntilIdle()
        reorderedVm.playExample(first, "水を飲みます。", TargetLanguage.JA, 0); advanceUntilIdle()
        assertTrue(reorderedPlayer.played.isEmpty())
        reorderedVm.playExample(second, "水をください。", TargetLanguage.JA, 0); advanceUntilIdle()
        reorderedVm.playExample(first, "水を飲みます。", TargetLanguage.JA, 1); advanceUntilIdle()
        assertTrue(reorderedPlayer.played.isEmpty())
        assertEquals(listOf(Triple("水をください。", TargetLanguage.JA, "us"), Triple("水を飲みます。", TargetLanguage.JA, "us")), voice.spoken.takeLast(2))
    }

    @Test fun `decoded Japanese example without Japanese clip never borrows English or headword`() = runTest(dispatcher) {
        val word = TujiJson.decodeFromString<WordDetail>("""{
          "id":"mizu","word":"水","targetLanguage":"ja","audioUrls":{"ja-JP":"word-ja"},
          "examples":[{"target":"水を飲みます。","en":"I drink water.","audioUrls":{"en-US":"first-en"}}]
        }""")
        val example = word.examples.single(); val player = Player(); val voice = Voice(setOf(TargetLanguage.JA))
        val vm = vm(word, player, voice, accent = "au"); vm.load(word.id); advanceUntilIdle()
        vm.playExample(example, "水を飲みます。", TargetLanguage.JA, 0); advanceUntilIdle()
        assertTrue(player.played.isEmpty())
        assertEquals(listOf(Triple("水を飲みます。", TargetLanguage.JA, "au")), voice.spoken)
        val noVoice = Voice(emptySet()); val noVoicePlayer = Player(); val noVoiceVm = vm(word, noVoicePlayer, noVoice, accent = "au")
        noVoiceVm.load(word.id); advanceUntilIdle()
        assertFalse(noVoiceVm.canPlayExample(example, "水を飲みます。", TargetLanguage.JA))
        noVoiceVm.playExample(example, "水を飲みます。", TargetLanguage.JA, 0); advanceUntilIdle()
        assertTrue(noVoicePlayer.played.isEmpty()); assertTrue(noVoice.spoken.isEmpty())
    }

    @Test fun `visible English target mismatch never plays same-owner stale clip`() = runTest(dispatcher) {
        val word = TujiJson.decodeFromString<WordDetail>("""{
          "id":"break","word":"break","targetLanguage":"en","examples":[
          {"target":"New sentence.","en":"Old sentence.","audioUrls":{"en-AU":"old-audio"}},
          {"target":"Valid sentence.","en":"Valid sentence.","audioUrls":{"en-AU":"valid-audio"}}]}
        """)
        val player = Player(); val voice = Voice(setOf(TargetLanguage.EN)); val vm = vm(word, player, voice, accent = "au")
        vm.load(word.id); advanceUntilIdle()
        vm.playExample(word.examples[0], "New sentence.", TargetLanguage.EN, 0); advanceUntilIdle()
        assertTrue(player.played.isEmpty()); assertEquals(listOf(Triple("New sentence.", TargetLanguage.EN, "au")), voice.spoken)
        vm.playExample(word.examples[1], "Valid sentence.", TargetLanguage.EN, 1); advanceUntilIdle()
        assertTrue(player.played.isEmpty())
        assertEquals(Triple("Valid sentence.", TargetLanguage.EN, "au"), voice.spoken.last())
    }

    @Test fun `Japanese source mismatch or missing never plays a same-owner clip`() = runTest(dispatcher) {
        val word = TujiJson.decodeFromString<WordDetail>("""{
          "id":"mizu","word":"水","targetLanguage":"ja","examples":[
          {"target":"新しい文。","translations":{"ja":"古い文。"},"audioUrls":{"ja-JP":"old-ja"}},
          {"target":"別の文。","audioUrls":{"ja-JP":"unknown-ja"}}]}
        """)
        val player = Player(); val voice = Voice(setOf(TargetLanguage.JA)); val vm = vm(word, player, voice)
        vm.load(word.id); advanceUntilIdle()
        vm.playExample(word.examples[0], "新しい文。", TargetLanguage.JA, 0); advanceUntilIdle()
        vm.playExample(word.examples[1], "別の文。", TargetLanguage.JA, 1); advanceUntilIdle()
        assertTrue(player.played.isEmpty())
        assertEquals(listOf(Triple("新しい文。", TargetLanguage.JA, "uk"), Triple("別の文。", TargetLanguage.JA, "uk")), voice.spoken)
    }
}
