package app.tuji.android.study

import app.tuji.android.core.model.LearningDirection
import app.tuji.android.core.model.ReviewQuestionKind
import app.tuji.android.core.model.StudyAnswerResponse
import app.tuji.android.core.model.StudyCard
import app.tuji.android.core.model.StudyExample
import app.tuji.android.core.model.StudyMode
import app.tuji.android.core.model.StudyQueueItem
import app.tuji.android.core.model.StudyQueueResponse
import app.tuji.android.core.model.StudyQueueWord
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.Word
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.network.StudyQueueReading
import app.tuji.android.core.study.ActiveAccount
import app.tuji.android.core.study.AnswerSubmitting
import app.tuji.android.core.study.DurableAnswerWriter
import app.tuji.android.core.study.ListeningQuestion
import app.tuji.android.core.model.ClipPlayback
import app.tuji.android.core.model.ClipPlaying
import app.tuji.android.core.study.StudyAnswerOutbox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Where the two pure decisions meet the performing half.
 *
 * [ListeningQuestion] and [app.tuji.android.core.study.ImageChoicePair] are
 * tested on their own; what only shows up here is whether the view model
 * actually *asks* them — the shape of bug that had `AnswerDrainWorker` enqueued
 * at launch and nowhere else.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReviewViewModelListeningTest {

    @get:Rule val temp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    /** A word id that the hash puts on a 聽句 slot, and one that it does not. */
    private val slotted = (0 until 500).map { "w$it" }.first { ListeningQuestion.fallsOnSlot(it) }
    private val offSlot = (0 until 500).map { "w$it" }.first { !ListeningQuestion.fallsOnSlot(it) }

    private fun example(level: String) = StudyExample(
        sentence = "窓を開けます。",
        cefrLevel = level,
        audioUrls = mapOf("ja-JP" to "https://clips.test/$level.mp3"),
        mentionedWordIds = listOf("answer"),
    )

    private fun item(id: String, examples: List<StudyExample>? = listOf(example("A2"), example("B1"))) =
        StudyQueueItem(
            card = StudyCard(id = "c-$id"),
            word = StudyQueueWord(
                id = id, word = "窓", chinese = "窗戶",
                imageUrl = "https://img.test/$id.webp",
                pronunciation = "", category = "bedroom",
                targetLanguage = TargetLanguage.JA,
            ),
            examples = examples,
        )

    /** A catalogue rich enough to yield a fair image distractor. */
    private val pool = (0 until 10).map {
        Word(
            id = "pool$it", word = "語$it", chinese = "詞$it",
            imageUrl = "https://img.test/pool$it.webp",
            category = "bedroom", targetLanguage = TargetLanguage.JA,
        )
    }

    private class FakePlayer(
        val playable: Boolean = true,
        val outcome: ClipPlayback = ClipPlayback.Finished,
    ) : ClipPlaying {
        var plays = 0
        var stops = 0
        var lastRate: Float? = null
        /** Held open so a test can assert on the state *while* it plays. */
        var gate: CompletableDeferred<Unit>? = null

        override fun canPlay(url: String?, online: Boolean) = playable && !url.isNullOrBlank()
        override suspend fun play(url: String?, rate: Float): ClipPlayback {
            plays += 1
            lastRate = rate
            gate?.await()
            return outcome
        }
        override fun stop() { stops += 1 }
    }

    private fun vm(
        queue: List<StudyQueueItem>,
        audio: ClipPlaying = FakePlayer(),
        online: Boolean = true,
        pool: List<Word> = this.pool,
        direction: LearningDirection = LearningDirection.ZH_JA,
        speech: WordSpeaking? = null,
    ): ReviewViewModel {
        val queues = object : StudyQueueReading {
            override suspend fun queue(
                mode: StudyMode, limit: Int, new: Int,
                categories: List<String>, lang: String, learning: LearningDirection,
            ) = StudyQueueResponse(queue = queue)
        }
        val outbox = StudyAnswerOutbox(File(temp.root, "o.json"), ActiveAccount { "u1" })
        return ReviewViewModel(
            queues = queues,
            writer = DurableAnswerWriter(
                AnswerSubmitting { StudyAnswerResponse(ok = true) }, outbox, backoff = {},
            ),
            direction = direction,
            accent = if (direction == LearningDirection.ZH_EN) "au" else "us",
            speech = speech,
            uiLang = "zh-Hant",
            pool = { pool },
            audio = audio,
            online = { online },
            nowMs = { 0L },
            scope = TestScope(dispatcher),
        )
    }

    private fun ReviewViewModel.studying() = state.value as ReviewViewModel.State.Studying

    @Test fun `Australian review word uses device voice without changing listening questions`() = runTest(dispatcher) {
        var spoken = ""
        var available = true
        val speech = object : WordSpeaking {
            override fun canSpeak(language: TargetLanguage) = available
            override fun canSpeak(language: TargetLanguage, accent: String) = available && language == TargetLanguage.EN && accent == "au"
            override suspend fun speak(text: String, language: TargetLanguage, accent: String) { spoken = "$text:$accent" }
            override fun stop() = Unit
        }
        val australian = item(slotted).let { it.copy(word = it.word.copy(word = "bond", targetLanguage = TargetLanguage.EN)) }
        val player = FakePlayer()
        val vm = vm(listOf(australian), audio = player, direction = LearningDirection.ZH_EN, speech = speech)
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        assertEquals(ReviewQuestionKind.PickWord, vm.studying().session.question!!.kind)
        assertTrue(vm.studying().canPlayWord)
        vm.playWord()
        advanceUntilIdle()
        assertEquals("bond:au", spoken)
        assertEquals(0, player.plays)

        available = false
        spoken = ""
        val unavailable = vm(listOf(australian), direction = LearningDirection.ZH_EN, speech = speech)
        unavailable.load(StudyMode.Review)
        advanceUntilIdle()
        assertFalse(unavailable.studying().canPlayWord)
        unavailable.playWord()
        advanceUntilIdle()
        assertEquals("", spoken)
    }

    @Test fun `interrupted word clip does not start obsolete speech fallback`() = runTest(dispatcher) {
        var spoken = 0
        val speech = object : WordSpeaking {
            override fun canSpeak(language: TargetLanguage) = true
            override suspend fun speak(text: String, language: TargetLanguage, accent: String) { spoken++ }
            override fun stop() = Unit
        }
        val australian = item(offSlot).let { it.copy(word = it.word.copy(word = "bond", targetLanguage = TargetLanguage.EN)) }
        val catalog = pool + Word(id = offSlot, word = "bond", chinese = "押金", imageUrl = "https://img.test/word.webp",
            category = "bedroom", targetLanguage = TargetLanguage.EN, audioUrls = mapOf("en-AU" to "https://clips.test/word.mp3"))
        val player = FakePlayer(outcome = ClipPlayback.Interrupted)
        val vm = vm(listOf(australian), audio = player, pool = catalog, direction = LearningDirection.ZH_EN, speech = speech)
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        vm.playWord()
        advanceUntilIdle()
        assertEquals(1, player.plays)
        assertEquals(0, spoken)
    }

    @Test fun `a slotted card with a clip is asked as 聽句`() = runTest(dispatcher) {
        val vm = vm(listOf(item(slotted)))
        vm.load(StudyMode.Review)
        advanceUntilIdle()

        val q = vm.studying().session.question!!
        assertEquals(ReviewQuestionKind.HearSentence, q.kind)
        assertEquals("窓を開けます。", q.example?.sentence)
        assertEquals("two pictures or it is not this question", 2, q.imageOptions?.size)
    }

    @Test fun `an off-slot card stays 選字`() = runTest(dispatcher) {
        val vm = vm(listOf(item(offSlot)))
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        assertEquals(ReviewQuestionKind.PickWord, vm.studying().session.question!!.kind)
    }

    @Test fun `offline with nothing cached asks 選字, not an unanswerable question`() =
        runTest(dispatcher) {
            val vm = vm(listOf(item(slotted)), audio = FakePlayer(playable = false))
            vm.load(StudyMode.Review)
            advanceUntilIdle()
            val q = vm.studying().session.question!!
            assertEquals(ReviewQuestionKind.PickWord, q.kind)
            assertNull(q.example)
        }

    @Test fun `a card with no sentence at all falls back`() = runTest(dispatcher) {
        val vm = vm(listOf(item(slotted, examples = null)))
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        assertEquals(ReviewQuestionKind.PickWord, vm.studying().session.question!!.kind)
    }

    @Test fun `a pool with no fair distractor falls back rather than showing one picture`() =
        runTest(dispatcher) {
            val vm = vm(listOf(item(slotted)), pool = emptyList())
            vm.load(StudyMode.Review)
            advanceUntilIdle()
            val q = vm.studying().session.question!!
            assertEquals(ReviewQuestionKind.PickWord, q.kind)
            assertNull(q.imageOptions)
        }

    @Test fun `the clip plays itself, without being asked`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = vm(listOf(item(slotted)), audio = player)
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        assertEquals(1, player.plays)
    }

    @Test fun `the card is answerable while the sentence is still playing`() = runTest(dispatcher) {
        val player = FakePlayer().apply { gate = CompletableDeferred() }
        val vm = vm(listOf(item(slotted)), audio = player)
        vm.load(StudyMode.Review)
        advanceUntilIdle()

        val q = vm.studying().session.question!!
        assertTrue("the card is drawn before the audio finishes", q.ready)
        assertTrue(q.isPlayingSentence)
        assertTrue("only the clock waits", q.awaitingAudio)

        player.gate!!.complete(Unit)
        advanceUntilIdle()
        val after = vm.studying().session.question!!
        assertFalse(after.isPlayingSentence)
        assertFalse("the clock starts when the sentence stops", after.awaitingAudio)
    }

    @Test fun `慢讀 asks for 0_8 and counts as a replay`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = vm(listOf(item(slotted)), audio = player)
        vm.load(StudyMode.Review)
        advanceUntilIdle()

        vm.replaySentence(rate = 0.8f)
        advanceUntilIdle()
        assertEquals(2, player.plays)
        assertEquals(0.8f, player.lastRate!!, 0.001f)
        assertEquals(1, vm.studying().session.question!!.replayCount)
    }

    @Test fun `a replay does not restart the clock`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = vm(listOf(item(slotted)), audio = player)
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        val started = vm.studying().session.question!!.startedAtMs

        vm.replaySentence()
        advanceUntilIdle()
        assertEquals(
            "a replay must not be a way to buy time",
            started, vm.studying().session.question!!.startedAtMs,
        )
    }

    @Test fun `這輪不做聽句題 converts the card and silences the clip`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = vm(listOf(item(slotted)), audio = player)
        vm.load(StudyMode.Review)
        advanceUntilIdle()

        vm.optOutOfListening()
        advanceUntilIdle()
        val q = vm.studying().session.question!!
        assertEquals(ReviewQuestionKind.PickWord, q.kind)
        assertNull(q.example)
        assertTrue("audio nobody asked to start must stop", player.stops >= 1)
        assertTrue(vm.studying().session.listeningOptedOut)
    }

    @Test fun `the eye lifts the blur and is recorded as a hint`() = runTest(dispatcher) {
        val vm = vm(listOf(item(slotted)))
        vm.load(StudyMode.Review)
        advanceUntilIdle()

        vm.revealSentence()
        val q = vm.studying().session.question!!
        assertTrue(q.sentenceRevealed)
        assertTrue("it costs the wrong-answer rating table", q.hinted)
    }

    @Test fun `picking a picture resolves on the first tap and never auto-rates`() =
        runTest(dispatcher) {
            val vm = vm(listOf(item(slotted)))
            vm.load(StudyMode.Review)
            advanceUntilIdle()

            val option = vm.studying().session.question!!.imageOptions!!.first { it.id == slotted }
            vm.pickImage(option)
            advanceUntilIdle()

            // Correct, instant — and still a sheet, because one of two pictures
            // is a coin flip and "unambiguous" is not true of it.
            assertEquals(
                app.tuji.android.core.study.ReviewRevealMode.Rate,
                vm.studying().revealMode,
            )
        }

    private fun withWordClip(id: String) = pool + Word(
        id = id, word = "窓", chinese = "窗戶",
        imageUrl = "https://img.test/$id.webp",
        category = "bedroom", targetLanguage = TargetLanguage.JA,
        audioUrls = mapOf("ja-JP" to "https://clips.test/word.mp3"),
    )

    @Test fun `a right pick reads the word once`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = vm(listOf(item(offSlot)), audio = player, pool = withWordClip(offSlot))
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        assertEquals(ReviewQuestionKind.PickWord, vm.studying().session.question!!.kind)

        vm.pick("窓")
        advanceUntilIdle()
        assertEquals(1, player.plays)
    }

    @Test fun `a wrong pick reads nothing`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = vm(listOf(item(offSlot)), audio = player, pool = withWordClip(offSlot))
        vm.load(StudyMode.Review)
        advanceUntilIdle()

        vm.pick("語0")
        advanceUntilIdle()
        assertEquals(0, player.plays)
    }

    // The word, and the card behind it

    /**
     * Answers a 選字 card right with [next] behind it, and stops past the flash
     * beat with the word still being read.
     */
    private fun readingTheWord(
        next: String,
        player: FakePlayer,
        scheduler: kotlinx.coroutines.test.TestCoroutineScheduler,
    ): ReviewViewModel {
        val vm = vm(listOf(item(offSlot), item(next)), audio = player, pool = withWordClip(offSlot))
        vm.load(StudyMode.Review)
        scheduler.advanceUntilIdle()
        assertEquals(ReviewQuestionKind.PickWord, vm.studying().session.question!!.kind)
        player.gate = CompletableDeferred()
        vm.pick("窓")
        scheduler.advanceTimeBy(1_000)
        scheduler.runCurrent()
        assertEquals("only the word has been played", 1, player.plays)
        return vm
    }

    /** The reported bug: 聽句 plays unasked, and cut the word off halfway. */
    @Test fun `a listening card waits for the word`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = readingTheWord(slotted, player, testScheduler)
        assertEquals("the answered card stays up", 0, vm.studying().session.index)

        player.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, vm.studying().session.index)
        assertEquals(ReviewQuestionKind.HearSentence, vm.studying().session.question!!.kind)
        assertEquals("then the sentence", 2, player.plays)
    }

    @Test fun `a 選字 card does not wait for the word`() = runTest(dispatcher) {
        val player = FakePlayer()
        val other = (0 until 500).map { "w$it" }
            .first { it != offSlot && !ListeningQuestion.fallsOnSlot(it) }
        val vm = readingTheWord(other, player, testScheduler)
        assertEquals(1, vm.studying().session.index)
        assertTrue("the word plays on over it", vm.studying().playingWord)
        assertEquals(0, player.stops)
        player.gate!!.complete(Unit)
    }

    @Test fun `the wait for the word is bounded`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = readingTheWord(slotted, player, testScheduler)
        testScheduler.advanceTimeBy(2_000)
        testScheduler.runCurrent()
        assertEquals("a clip still downloading must not hold the session up", 1, vm.studying().session.index)
        assertFalse("the word lost the player", vm.studying().playingWord)
        player.gate!!.complete(Unit)
    }

    @Test fun `leaving while the word is read does not advance`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = readingTheWord(slotted, player, testScheduler)
        vm.leave()
        advanceUntilIdle()
        assertEquals(0, vm.studying().session.index)
        assertEquals(1, player.plays)
    }

    @Test fun `leaving stops the audio`() = runTest(dispatcher) {
        val player = FakePlayer()
        val vm = vm(listOf(item(slotted)), audio = player)
        vm.load(StudyMode.Review)
        advanceUntilIdle()

        vm.leave()
        assertTrue("must not narrate the screen the user went to", player.stops >= 1)
    }

    @Test fun `the payload records the listening activity`() = runTest(dispatcher) {
        val vm = vm(listOf(item(slotted)))
        vm.load(StudyMode.Review)
        advanceUntilIdle()
        val q = vm.studying().session.question!!
        assertNotNull(q.example)
        assertEquals("listening", q.kind.activity)
    }
}
