package app.tuji.android.core.scenes

import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Test

/** Scheduling, phrasing choice, per-account progress and resume — the rules tuji-ios's tests hold. */
class ScenePracticeTest {
    private fun phrasing(id: String, role: String, speed: String = "normal", ambience: Boolean = false) =
        """{"id":"$id","role":"$role","speaker":"clerk","text":"温めますか？","voice":"Aoede","speed":"$speed","ambience":$ambience,"screen":null,"audio":"$id.mp3"}"""

    private fun question(id: String) = """
        {"id":"$id","kind":"listening","goal":{"zh-Hant":"g","zh-Hans":"g","en":"g"},
         "phrasings":[${phrasing("$id.p1", "first")},${phrasing("$id.p2", "review")},${phrasing("$id.p3", "review", "fast", true)},${phrasing("$id.p4", "review")}],
         "choices":[{"id":"a","text":{"zh-Hant":"a","zh-Hans":"a","en":"a"},"correct":true},
                    {"id":"b","text":{"zh-Hant":"b","zh-Hans":"b","en":"b"},"correct":false}],
         "response":{"text":"お願いします","audio":null,"voice":null},
         "explanation":{"zh-Hant":"e","zh-Hans":"e","en":"e"},"wordIds":[]}
    """.trimIndent()

    private val scene: PracticeScene = SceneCatalog.json.decodeFromString(
        PracticeScene.serializer(),
        """{"schemaVersion":3,"id":"s","revision":1,"destination":"japan","audience":{"primary":"travel"},"access":"free",
            "title":{"zh-Hant":"t","zh-Hans":"t","en":"t"},"summary":{"zh-Hant":"s","zh-Hans":"s","en":"s"},
            "questions":[${listOf("s.q0", "s.q1", "s.q2").joinToString(",") { question(it) }}]}""",
    )

    private val nov8 = LocalDay.of(2026, 11, 8)
    private val nov9 = LocalDay.of(2026, 11, 9)

    private fun store() = SceneProgressStore(Files.createTempDirectory("scenes").toFile()).apply { use("acct") }

    @Test fun `first practice uses the first phrasing, the first review a clear one, the last the fast one with ambience`() {
        val q = scene.questions[0]
        assertEquals("s.q0.p1", ScenePractice.phrasing(q, QuestionProgress(), PracticeMode.First)?.id?.raw)
        val due = QuestionProgress(QuestionStage.AwaitingReview(nov9), setOf(PhrasingId("s.q0.p1")))
        assertEquals("s.q0.p2", ScenePractice.phrasing(q, due, PracticeMode.Review)?.id?.raw)
        assertEquals("s.q0.p3", ScenePractice.phrasing(q, due.copy(passes = 1), PracticeMode.Review)?.id?.raw)
    }

    @Test fun `a review prefers an unheard phrasing but never spends the hardest early, and a rehearsal spends none`() {
        val q = scene.questions[0]
        val early = QuestionProgress(QuestionStage.AwaitingReview(nov9))
        val heard = setOf(PhrasingId("s.q0.p1"), PhrasingId("s.q0.p2"))
        assertEquals("s.q0.p4", ScenePractice.phrasing(q, early.copy(usedPhrasingIds = heard), PracticeMode.Review)?.id?.raw)
        val allClear = heard + PhrasingId("s.q0.p4")
        assertEquals("s.q0.p2", ScenePractice.phrasing(q, early.copy(usedPhrasingIds = allClear), PracticeMode.Review)?.id?.raw)
        assertEquals("s.q0.p1", ScenePractice.phrasing(q, early, PracticeMode.Rehearsal)?.id?.raw)
    }

    @Test fun `two reviews understood in a row finish a 問句, and a miss starts over`() {
        val q = scene.questions[0]
        val step = PracticeStep(0, PracticeMode.Review, q.phrasings[1])
        fun review(progress: QuestionProgress, understood: Boolean) = ScenePractice.completing(progress, step, understood, nov9)
        val once = review(QuestionProgress(QuestionStage.AwaitingReview(nov9)), true)
        assertEquals(QuestionStage.AwaitingReview(LocalDay.of(2026, 11, 12)), once.stage)
        assertEquals(1, once.passes)
        assertEquals(QuestionStage.Reviewed, review(once, true).stage)
        val missed = review(once, false)
        assertEquals(QuestionStage.AwaitingReview(LocalDay.of(2026, 11, 10)), missed.stage)
        assertEquals(0, missed.passes)
        assertEquals(1, review(missed, true).passes)
    }

    @Test fun `days until counts calendar days`() {
        assertEquals(3, LocalDay.of(2026, 12, 30).daysUntil(LocalDay.of(2027, 1, 2)))
    }

    @Test fun `a file from before passes still reads`() {
        val old = """{"stage":{"type":"reviewed"},"usedPhrasingIds":["p"]}"""
        assertEquals(
            QuestionProgress(QuestionStage.Reviewed, setOf(PhrasingId("p"))),
            SceneCatalog.json.decodeFromString(QuestionProgress.serializer(), old),
        )
    }

    @Test fun `a review is due the next local day, and an overdue one is still due`() {
        val step = ScenePractice.plan(scene, SceneProgressBook(), nov8).first()
        val after = ScenePractice.completing(QuestionProgress(), step, false, nov8)
        assertEquals(QuestionStage.AwaitingReview(nov9), after.stage)
        assertEquals(PracticeMode.Rehearsal, ScenePractice.mode(after, nov8))
        assertEquals(PracticeMode.Review, ScenePractice.mode(after, nov9))
        assertEquals(PracticeMode.Review, ScenePractice.mode(after, LocalDay.of(2026, 11, 20)))
        assertEquals(LocalDay.of(2027, 1, 1), LocalDay.of(2026, 12, 31).addingDays(1))
    }

    @Test fun `a pass that ends on the reveal is recorded, and the next review is tomorrow`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        repeat(3) {
            session.answer(session.currentAttempt, "b")
            session.answer(session.currentAttempt, "a")
            session.next(session.currentAttempt)
        }
        val finished = session.phase.value as ScenePracticeSession.Phase.Finished
        assertEquals(SceneStatus.ReviewLater(nov9), finished.summary.status)
        assertEquals(listOf(1, 1, 1), finished.summary.results.map { it.wrongTries })
        assertTrue(store.book.value.cursors.isEmpty())
        assertEquals(SceneId("s"), store.book.value.lastSceneId)
    }

    @Test fun `quitting before the reveal reopens that 問句, from a new session on the same file`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        val first = SceneProgressStore(dir).apply { use("acct") }
        ScenePracticeSession(scene, first, today = { nov8 }).apply {
            answer(currentAttempt, "a")
            next(currentAttempt)
        }
        val again = SceneProgressStore(dir).apply { use("acct") }
        val session = ScenePracticeSession(scene, again, today = { nov8 })
        assertEquals(1, session.currentStep?.questionIndex)
        assertEquals(2, scene.resumeNumber(again.book.value))
    }

    @Test fun `missed or hinted 問句 come first on the summary`() {
        val session = ScenePracticeSession(scene, store(), today = { nov8 })
        session.answer(session.currentAttempt, "a"); session.next(session.currentAttempt)
        session.noteHint(session.currentAttempt); session.answer(session.currentAttempt, "a"); session.next(session.currentAttempt)
        session.answer(session.currentAttempt, "b"); session.answer(session.currentAttempt, "a"); session.next(session.currentAttempt)
        val results = (session.phase.value as ScenePracticeSession.Phase.Finished).summary.results
        assertEquals(listOf("s.q1", "s.q2", "s.q0"), results.map { it.question.id.raw })
    }

    @Test fun `the reply last said on a step is kept, and nothing is said once revealed`() {
        val no = StageReply("no", "大丈夫です", LocalizedText("", "", ""), false, LocalizedText("", "", ""))
        val yes = StageReply("yes", "お願いします", LocalizedText("", "", ""), true, LocalizedText("", "", ""))
        val staged = scene.copy(stage = SceneStage(emptyList(), mapOf(scene.questions[0].id.raw to StageStep(background = "counter", replies = listOf(no, yes)))))
        val session = ScenePracticeSession(staged, store(), today = { nov8 })
        session.reply(session.currentAttempt, no.id)
        assertEquals("no", session.chosenReply(0))
        session.reply(session.currentAttempt, yes.id)
        assertEquals("yes", session.chosenReply(0))
        session.reply(session.currentAttempt, no.id)
        assertEquals("yes", session.chosenReply(0))
        assertNull(session.chosenReply(1))
    }

    @Test fun `asking again keeps the hardest phrasing for the review`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        assertEquals("s.q0.p2.mp3", session.askAgain(session.currentAttempt)?.audio)
        assertEquals("s.q0.p4.mp3", session.askAgain(session.currentAttempt)?.audio)
        assertEquals("s.q0.p2.mp3", session.askAgain(session.currentAttempt)?.audio)
        assertEquals(
            setOf(PhrasingId("s.q0.p2"), PhrasingId("s.q0.p4")),
            store.book.value.progress(SceneQuestionId("s.q0")).usedPhrasingIds,
        )
        session.answer(session.currentAttempt, "a")

        val first = reviewOn(store, nov9)
        assertEquals(PracticeMode.Review, first.currentStep?.mode)
        assertEquals("s.q0.p2", first.currentStep?.phrasing?.id?.raw)
        repeat(4) { first.askAgain(first.currentAttempt) }
        assertTrue(PhrasingId("s.q0.p3") !in store.book.value.progress(q0).usedPhrasingIds)
        // Asking again does not make it a miss.
        first.answer(first.currentAttempt, "a")
        assertEquals(1, store.book.value.progress(q0).passes)

        val last = reviewOn(store, LocalDay.of(2026, 11, 12))
        assertEquals("s.q0.p3", last.currentStep?.phrasing?.id?.raw)
        last.answer(last.currentAttempt, "a")
        assertEquals(QuestionStage.Reviewed, store.book.value.progress(q0).stage)
    }

    @Test fun `the last review may ask for every phrasing left`() {
        val store = store()
        ScenePracticeSession(scene, store, today = { nov8 }).also { it.answer(it.currentAttempt, "a") }
        reviewOn(store, nov9).also { it.answer(it.currentAttempt, "a") }
        assertEquals("s.q0.p4.mp3", reviewOn(store, LocalDay.of(2026, 11, 12)).let { it.askAgain(it.currentAttempt) }?.audio)
    }

    @Test fun `a review with help or a wrong try comes back tomorrow`() {
        for (helped in listOf(true, false)) {
            val store = store()
            ScenePracticeSession(scene, store, today = { nov8 }).also { it.answer(it.currentAttempt, "a") }
            val review = reviewOn(store, nov9)
            if (helped) review.noteHint(review.currentAttempt) else review.answer(review.currentAttempt, "b")
            review.answer(review.currentAttempt, "a")
            // A hint after the answer changes nothing.
            review.noteHint(review.currentAttempt)
            assertEquals(0, store.book.value.progress(q0).passes)
            assertEquals(QuestionStage.AwaitingReview(LocalDay.of(2026, 11, 10)), store.book.value.progress(q0).stage)
            while (review.phase.value is ScenePracticeSession.Phase.Practising) {
                review.next(review.currentAttempt)
                review.answer(review.currentAttempt, "a")
            }
            val summary = (review.phase.value as ScenePracticeSession.Phase.Finished).summary
            assertEquals(listOf(q0), summary.results.filter { it.comesBack }.map { it.question.id })
        }
    }

    private val q0 = SceneQuestionId("s.q0")

    /** A pass on that day, on `s.q0`. */
    @Test fun `an old book without finishedScenes decodes`() {
        val json = Json { ignoreUnknownKeys = true; allowStructuredMapKeys = true }
        val book = json.decodeFromString(SceneProgressBook.serializer(), """{"questions":{},"cursors":{}}""")
        assertTrue(book.finishedScenes.isEmpty())
    }

    @Test fun `finishedScenes survive the store's file round trip`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        val store = SceneProgressStore(dir).apply { use("acct") }
        store.update { it.copy(finishedScenes = setOf(SceneId("s"))) }
        assertEquals(setOf(SceneId("s")), SceneProgressStore(dir).apply { use("acct") }.book.value.finishedScenes)
    }

    @Test fun `safety guidance appears on a valid attempt and resets on next question`() {
        val safety = LocalizedText("保持安全", "保持安全", "Stay safe")
        val questions = scene.questions.toMutableList()
        questions[0] = questions[0].copy(safetyAfterAttempt = safety)
        val withSafety = scene.copy(schemaVersion = 4, questions = questions)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { scene.copy(questions = questions) }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { scene.copy(schemaVersion = 5, questions = questions) }
        val session = ScenePracticeSession(withSafety, store(), today = { nov8 })
        assertEquals(null, session.safetyAfterAttempt)
        session.answer(session.currentAttempt, "not-a-choice")
        assertEquals(null, session.safetyAfterAttempt)
        session.answer(session.currentAttempt, "b")
        assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.AnsweredWrong)
        assertEquals(safety, session.safetyAfterAttempt)
        session.answer(session.currentAttempt, "a")
        assertEquals(safety, session.safetyAfterAttempt)
        org.junit.Assert.assertFalse(((session.phase.value as ScenePracticeSession.Phase.Practising).question as ScenePracticeSession.QuestionPhase.Revealed).firstTry)
        session.next(session.currentAttempt)
        assertEquals(null, session.safetyAfterAttempt)
        val correctFirst = ScenePracticeSession(withSafety, store(), today = { nov8 })
        correctFirst.answer(correctFirst.currentAttempt, "a")
        assertEquals(safety, correctFirst.safetyAfterAttempt)
    }

    @Test fun `safety is visible when progress cannot be saved`() {
        val safety = LocalizedText("注意安全", "注意安全", "Stay safe")
        val questions = scene.questions.toMutableList()
        questions[0] = questions[0].copy(safetyAfterAttempt = safety)
        val logs = mutableListOf<String>()
        val directory = Files.createTempDirectory("scene-unwritable-directory").toFile()
        val failingStore = SceneProgressStore(directory, log = { logs.add(it) }).apply {
            use("acct")
            replaceFile = { _, _ -> throw java.io.IOException("test write failure") }
        }
        val session = ScenePracticeSession(scene.copy(schemaVersion = 4, questions = questions), failingStore, today = { nov8 })
        session.answer(session.currentAttempt, "a")
        assertEquals(safety, session.safetyAfterAttempt)
        assertTrue(logs.any { it.contains("not saved") })
    }

    @Test fun `before question confirmation guards each attempt and stale callbacks`() {
        val context = LocalizedText("背景", "背景", "Context")
        val questions = scene.questions.map { it.copy(beforeQuestion = context) }
        val book = store()
        val session = ScenePracticeSession(scene.copy(schemaVersion = 4, questions = questions), book, today = { nov8 })
        val first = session.currentAttempt
        val phase = session.phase.value
        val progress = book.book.value
        assertNull(session.playbackLease(first))
        org.junit.Assert.assertFalse(session.isCurrentAttempt(first))
        org.junit.Assert.assertFalse(session.noteHint(first))
        assertNull(session.askAgain(first))
        session.answer(first, "a")
        assertEquals(phase, session.phase.value)
        assertEquals(progress, book.book.value)
        assertTrue(session.confirmBeforeQuestion(first))
        org.junit.Assert.assertNotNull(session.playbackLease(first))
        session.answer(first, "b")
        assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.AnsweredWrong)
        session.answer(first, "a")
        session.next(first)
        val second = session.currentAttempt
        val secondPhase = session.phase.value
        org.junit.Assert.assertFalse(session.confirmBeforeQuestion(first))
        assertNull(session.playbackLease(second))
        session.answer(second, "a")
        assertEquals(secondPhase, session.phase.value)
        assertTrue(session.confirmBeforeQuestion(second))
        session.answer(second, "a")
        assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.Revealed)
        book.use("another")
        org.junit.Assert.assertFalse(session.confirmBeforeQuestion(second))
        assertNull(session.playbackLease(second))
    }

    @Test fun `before question blocks staged replies and machine actions until confirmed`() {
        val context = LocalizedText("背景", "背景", "Context")
        val reply = StageReply("ok", "yes", context, true, context)
        val questions = scene.questions.map { it.copy(beforeQuestion = context) }
        val staged = scene.copy(schemaVersion = 4, questions = questions,
            stage = SceneStage(emptyList(), questions.associate { it.id.raw to StageStep("counter", replies = listOf(reply)) }))
        val session = ScenePracticeSession(staged, store(), today = { nov8 })
        val token = session.currentAttempt
        org.junit.Assert.assertFalse(session.reply(token, "ok"))
        assertNull(session.chosenReply(0))
        assertTrue(session.confirmBeforeQuestion(token))
        assertTrue(session.reply(token, "ok"))

        val screens = questions.map { it.copy(kind = SceneQuestion.Kind.Screen) }
        val machines = scene.copy(schemaVersion = 4, questions = screens,
            stage = SceneStage(emptyList(), screens.associate { it.id.raw to StageStep("counter", machine = StageMachine(MachineKind.AgeConfirm, expect = "yes")) }))
        val machineSession = ScenePracticeSession(machines, store(), today = { nov8 })
        val machineToken = machineSession.currentAttempt
        val originalMachine = machineSession.currentMachine
        assertNull(machineSession.machineAction(machineToken, MachineAction.AnswerAge(AgeAnswer.No)))
        assertNull(machineSession.resetMachine(machineToken))
        assertEquals(originalMachine, machineSession.currentMachine)
        assertTrue(machineSession.confirmBeforeQuestion(machineToken))
        org.junit.Assert.assertNotNull(machineSession.machineAction(machineToken, MachineAction.AnswerAge(AgeAnswer.No)))
        org.junit.Assert.assertNotNull(machineSession.resetMachine(machineToken))
    }

    @Test fun `review also requires context confirmation and old questions do not`() {
        val context = LocalizedText("背景", "背景", "Context")
        val questions = scene.questions.map { it.copy(beforeQuestion = context) }
        val book = store()
        book.update { old -> old.copy(questions = questions.associate { it.id to QuestionProgress(QuestionStage.AwaitingReview(nov8)) }) }
        val session = ScenePracticeSession(scene.copy(schemaVersion = 4, questions = questions), book, today = { nov8 })
        assertEquals(PracticeMode.Review, session.currentStep?.mode)
        val token = session.currentAttempt
        assertNull(session.askAgain(token))
        assertNull(session.playbackLease(token))
        assertTrue(session.confirmBeforeQuestion(token))
        org.junit.Assert.assertNotNull(session.playbackLease(token))
        val legacy = ScenePracticeSession(scene, store(), today = { nov8 })
        org.junit.Assert.assertNotNull(legacy.playbackLease(legacy.currentAttempt))
    }

    @Test fun `old choice callback cannot answer next question with same choice ids`() {
        val book = store()
        val questions = scene.questions.toMutableList()
        questions[1] = questions[1].copy(safetyAfterAttempt = LocalizedText("安全", "安全", "Safety"))
        val session = ScenePracticeSession(scene.copy(schemaVersion = 4, questions = questions), book, today = { nov8 })
        val old = session.currentAttempt
        session.answer(old, "a")
        session.next(session.currentAttempt)
        val before = book.book.value
        val phase = session.phase.value
        session.answer(old, "a")
        assertEquals(phase, session.phase.value)
        assertEquals(before, book.book.value)
        assertNull(session.safetyAfterAttempt)
        session.answer(session.currentAttempt, "b")
        session.answer(session.currentAttempt, "a")
        assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.Revealed)
    }

    @Test fun `stage reply is resolved by current question and stale callbacks cannot select next`() {
        val text = LocalizedText("x", "x", "x")
        val good = StageReply("same", "yes", text, true, text)
        val bad = StageReply("bad", "no", text, false, text)
        val staged = scene.copy(stage = SceneStage(emptyList(), scene.questions.associate { it.id.raw to StageStep("counter", replies = listOf(good, bad)) }))
        val book = store(); val session = ScenePracticeSession(staged, book, today = { nov8 }); val old = session.currentAttempt
        org.junit.Assert.assertFalse(session.reply(old, "unknown"))
        assertNull(session.chosenReply(0))
        assertEquals(ScenePracticeSession.QuestionPhase.Presenting, (session.phase.value as ScenePracticeSession.Phase.Practising).question)
        assertTrue(session.reply(old, "bad")); assertTrue(session.reply(old, "same")); session.next(session.currentAttempt)
        val before = book.book.value; val phase = session.phase.value
        org.junit.Assert.assertFalse(session.reply(old, "same")); session.answer(old, "a")
        assertNull(session.chosenReply(1))
        assertEquals(phase, session.phase.value); assertEquals(before, book.book.value)
        session.reply(session.currentAttempt, "same")
        assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.Revealed)
    }

    @Test fun `machine result comes from current session transitions and old machine actions are ignored`() {
        val questions = scene.questions.map { it.copy(kind = SceneQuestion.Kind.Screen) }
        val staged = scene.copy(questions = questions, stage = SceneStage(emptyList(), questions.associate { it.id.raw to StageStep("counter", machine = StageMachine(MachineKind.AgeConfirm, expect = "yes")) }))
        val book = store(); val session = ScenePracticeSession(staged, book, today = { nov8 }); val old = session.currentAttempt
        org.junit.Assert.assertNotNull(session.currentMachine)
        org.junit.Assert.assertNotNull(session.machineAction(old, MachineAction.AnswerAge(AgeAnswer.No)))
        assertTrue((session.phase.value as ScenePracticeSession.Phase.Practising).question is ScenePracticeSession.QuestionPhase.AnsweredWrong)
        session.resetMachine(old)
        session.machineAction(old, MachineAction.AnswerAge(AgeAnswer.Yes)); session.next(session.currentAttempt)
        val before = book.book.value; val phase = session.phase.value
        assertNull(session.machineAction(old, MachineAction.AnswerAge(AgeAnswer.Yes)))
        assertEquals(phase, session.phase.value); assertEquals(before, book.book.value)
    }

    @Test fun `old question hint and replay callbacks cannot touch the next question`() {
        val book = store()
        val session = ScenePracticeSession(scene, book, today = { nov8 })
        val old = session.currentAttempt
        session.answer(old, "a")
        session.next(session.currentAttempt)
        val phase = session.phase.value
        val before = book.book.value
        org.junit.Assert.assertFalse(session.noteHint(old))
        assertNull(session.askAgain(old))
        org.junit.Assert.assertFalse(session.isCurrentAttempt(old))
        assertEquals(phase, session.phase.value)
        assertEquals(before, book.book.value)
        // Same choice IDs are present in both questions; the current token still works.
        assertTrue(session.noteHint(session.currentAttempt))
        org.junit.Assert.assertNotNull(session.askAgain(session.currentAttempt))
        session.answer(session.currentAttempt, "a")
        val revealed = session.phase.value
        val after = book.book.value
        session.next(old)
        assertEquals(revealed, session.phase.value)
        assertEquals(after, book.book.value)
    }

    @Test fun `protected word callback requires current correct attempt and owner`() {
        val protected = scene.copy(schemaVersion = 4, questions = scene.questions.map {
            it.copy(wordIds = listOf("secret"), wordReveal = SceneQuestion.WordReveal.AfterResolution)
        })
        val book = store()
        val session = ScenePracticeSession(protected, book, today = { nov8 })
        val a = session.currentAttempt
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(a, "secret"))
        session.answer(a, "b")
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(a, "secret"))
        session.next(a) // no skip/next before a correct answer
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(a, "secret"))
        session.answer(a, "a")
        assertTrue(session.canOpenRelatedWord(a, "secret"))
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(a, "other"))
        session.next(a)
        val b = session.currentAttempt
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(a, "secret"))
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(b, "secret"))
        session.answer(b, "a")
        assertTrue(session.canOpenRelatedWord(b, "secret"))
        book.use("other")
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(b, "secret"))
        book.use("acct")
        org.junit.Assert.assertFalse(session.canOpenRelatedWord(b, "secret"))
    }

    @Test fun `response playback requires current revealed attempt and owner`() {
        val book = store()
        val session = ScenePracticeSession(scene, book, today = { nov8 })
        val a = session.currentAttempt
        org.junit.Assert.assertFalse(session.canPlayResponse(a))
        session.answer(a, "b")
        org.junit.Assert.assertFalse(session.canPlayResponse(a))
        session.answer(a, "a")
        assertTrue(session.canPlayResponse(a))
        session.next(a)
        val b = session.currentAttempt
        org.junit.Assert.assertFalse(session.canPlayResponse(a))
        org.junit.Assert.assertFalse(session.canPlayResponse(b))
        session.answer(b, "a")
        assertTrue(session.canPlayResponse(b))
        book.use("other")
        org.junit.Assert.assertFalse(session.canPlayResponse(b))
        book.use("acct")
        org.junit.Assert.assertFalse(session.canPlayResponse(b))
    }

    @Test fun `old account replay is rejected even when another phrasing exists`() {
        val control = ScenePracticeSession(scene, store(), today = { nov8 })
        org.junit.Assert.assertNotNull(control.askAgain(control.currentAttempt))
        val book = store()
        val old = ScenePracticeSession(scene, book, today = { nov8 })
        val phase = old.phase.value
        book.use("other")
        val other = book.book.value
        assertNull(old.askAgain(old.currentAttempt))
        assertEquals(phase, old.phase.value)
        assertEquals(other, book.book.value)
        book.use("acct")
        val restored = book.book.value
        assertNull(old.askAgain(old.currentAttempt))
        assertEquals(phase, old.phase.value)
        assertEquals(restored, book.book.value)
    }

    @Test fun `reaching the done page marks the scene finished`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        repeat(3) {
            session.answer(session.currentAttempt, "a")
            session.next(session.currentAttempt)
        }
        assertTrue(session.phase.value is ScenePracticeSession.Phase.Finished)
        assertEquals(setOf(SceneId("s")), store.book.value.finishedScenes)
    }

    @Test fun `quitting midway does not mark it`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        session.answer(session.currentAttempt, "a")
        session.next(session.currentAttempt)
        assertTrue(store.book.value.finishedScenes.isEmpty())
    }

    @Test fun `answering the last 問句 without pressing next does not mark it`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        repeat(2) {
            session.answer(session.currentAttempt, "a")
            session.next(session.currentAttempt)
        }
        session.answer(session.currentAttempt, "a")
        assertTrue(store.book.value.finishedScenes.isEmpty())
    }

    @Test fun `a session with nothing to practise opens on the done page and marks it`() {
        val store = store()
        val empty = StageRoute(id = "r", title = LocalizedText("t", "t"), intent = LocalizedText("i", "i"), enter = LocalizedText("e", "e"), questions = emptyList())
        val session = ScenePracticeSession(scene, store, route = empty, today = { nov8 })
        assertTrue(session.steps.isEmpty())
        assertTrue(session.phase.value is ScenePracticeSession.Phase.Finished)
        assertEquals(setOf(SceneId("s")), store.book.value.finishedScenes)
    }

    @Test fun `finishing still clears the cursor and sets the last scene`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        repeat(3) {
            session.answer(session.currentAttempt, "a")
            session.next(session.currentAttempt)
        }
        assertEquals(SceneId("s"), store.book.value.lastSceneId)
        assertTrue(store.book.value.cursors.isEmpty())
    }

    private fun reviewOn(store: SceneProgressStore, day: LocalDay): ScenePracticeSession {
        store.update { it.copy(cursors = emptyMap()) }
        return ScenePracticeSession(scene, store, today = { day })
    }

    @Test fun `status walks not started, in progress, review due, complete`() {
        var book = SceneProgressBook()
        assertEquals(SceneStatus.NotStarted, ScenePractice.status(scene, book, nov8))
        book = book.copy(questions = mapOf(SceneQuestionId("s.q0") to QuestionProgress(QuestionStage.AwaitingReview(nov9))))
        assertEquals(SceneStatus.InProgress(1, 3), ScenePractice.status(scene, book, nov8))
        assertEquals(SceneStatus.ReviewDue(1), ScenePractice.status(scene, book, nov9))
        book = book.copy(questions = scene.questions.associate { it.id to QuestionProgress(QuestionStage.Reviewed) })
        assertEquals(SceneStatus.Complete, ScenePractice.status(scene, book, nov9))
    }

    // ---- 練到一半 kept by 問句 ID (plan Task 1) ----

    /** The fields a build from before `resumeAt` reads and writes back; it drops the rest. */
    @Serializable
    private data class OlderBook(
        val questions: Map<SceneQuestionId, QuestionProgress> = emptyMap(),
        val cursors: Map<SceneId, Int> = emptyMap(),
        val lastSceneId: SceneId? = null,
    )

    private val fileJson = Json { ignoreUnknownKeys = true; allowStructuredMapKeys = true }
    private val bundled = SceneCatalog.of(listOf(scene))
    private fun q(raw: String) = SceneQuestionId(raw)

    /** `scene` as a later revision lists it: `inserted` before the rest, `removed` gone, `added` at the end. */
    private fun revised(inserted: List<String> = emptyList(), removed: Set<String> = emptySet(), added: List<String> = emptyList()) =
        SceneCatalog.json.decodeFromString(
            PracticeScene.serializer(),
            """{"schemaVersion":3,"id":"s","revision":2,"destination":"japan","audience":{"primary":"travel"},"access":"free",
                "title":{"zh-Hant":"t","zh-Hans":"t","en":"t"},"summary":{"zh-Hant":"s","zh-Hans":"s","en":"s"},
                "questions":[${(inserted + listOf("s.q0", "s.q1", "s.q2").filter { it !in removed } + added).joinToString(",") { question(it) }}]}""",
        )

    private fun fileIn(dir: java.io.File, text: String) = dir.resolve("acct.json").apply { writeText(text) }
    private fun older(dir: java.io.File) = fileJson.decodeFromString(OlderBook.serializer(), dir.resolve("acct.json").readText())
    private fun opened(dir: java.io.File) = SceneProgressStore(dir, bundled = { bundled }).apply { use("acct") }

    @Test fun `an old index cursor becomes the question it pointed at`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        fileIn(dir, """{"questions":{},"cursors":{"s":2}}""")
        val store = opened(dir)
        assertEquals(mapOf(SceneId("s") to q("s.q2")), store.book.value.cursors)
        // Saved at once, with the number beside it for a build that still reads numbers.
        assertEquals(2, older(dir).cursors[SceneId("s")])
        assertTrue(dir.resolve("acct.json").readText().contains("\"resumeAt\""))
    }

    @Test fun `an old cursor past the end is dropped`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        fileIn(dir, """{"questions":{},"cursors":{"s":7}}""")
        val store = opened(dir)
        assertTrue(store.book.value.cursors.isEmpty())
        assertTrue(store.book.value.legacyCursors.isEmpty())
        assertNull(older(dir).cursors[SceneId("s")])
    }

    @Test fun `an old cursor of a scene the app does not bring is kept as it was`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        fileIn(dir, """{"questions":{},"cursors":{"gone":1}}""")
        val store = opened(dir)
        assertTrue(store.book.value.cursors.isEmpty())
        assertEquals(mapOf(SceneId("gone") to 1), store.book.value.legacyCursors)
        store.update { it.copy(lastSceneId = SceneId("s")) }
        assertEquals(1, older(dir).cursors[SceneId("gone")])
    }

    @Test fun `the question id wins over the number written beside it`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        fileIn(dir, """{"questions":{},"resumeAt":{"s":"s.q1"},"cursors":{"s":0}}""")
        assertEquals(q("s.q1"), opened(dir).book.value.cursors[SceneId("s")])
    }

    @Test fun `a question inserted before the cursor does not move it`() {
        val book = SceneProgressBook(cursors = mapOf(SceneId("s") to q("s.q1")))
        val later = revised(inserted = listOf("s.q-new"))
        assertEquals(q("s.q1"), later.questions[ScenePractice.plan(later, book, nov8).first().questionIndex].id)
        assertEquals(3, later.resumeNumber(book))
    }

    @Test fun `a cursor on a removed question starts from the first owed`() {
        val book = SceneProgressBook(
            questions = mapOf(q("s.q0") to QuestionProgress(QuestionStage.Reviewed)),
            cursors = mapOf(SceneId("s") to q("s.q1")),
        )
        val later = revised(removed = setOf("s.q1"))
        assertEquals(q("s.q2"), later.questions[ScenePractice.plan(later, book, nov8).first().questionIndex].id)
    }

    @Test fun `revising a scene keeps progress and only new questions are unpractised`() {
        val book = SceneProgressBook(
            questions = mapOf(
                q("s.q0") to QuestionProgress(QuestionStage.AwaitingReview(nov9)),
                q("s.q1") to QuestionProgress(QuestionStage.AwaitingReview(nov9)),
            ),
            cursors = mapOf(SceneId("s") to q("s.q2")),
        )
        val later = revised(added = listOf("s.q3"))
        assertEquals(SceneStatus.InProgress(2, 4), ScenePractice.status(later, book, nov8))
        assertEquals(listOf(q("s.q2"), q("s.q3")), ScenePractice.plan(later, book, nov8).map { later.questions[it.questionIndex].id })
        assertEquals(3, later.resumeNumber(book))
    }

    @Test fun `a session saves the question it shows, not its number`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        val store = SceneProgressStore(dir, bundled = { bundled }).apply { use("acct") }
        ScenePracticeSession(scene, store, today = { nov8 }).apply { answer(currentAttempt, "a"); next(currentAttempt) }
        assertEquals(mapOf(SceneId("s") to q("s.q1")), store.book.value.cursors)
        assertEquals(1, older(dir).cursors[SceneId("s")])
    }

    @Test fun `a bundled cursor survives an older app reading and writing`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        opened(dir).update { it.copy(cursors = mapOf(SceneId("s") to q("s.q1"))) }
        val old = older(dir)
        assertEquals(1, old.cursors[SceneId("s")])
        // The older build writes back only what it knows: `resumeAt` is gone.
        fileIn(dir, fileJson.encodeToString(OlderBook.serializer(), old))
        assertEquals(q("s.q1"), opened(dir).book.value.cursors[SceneId("s")])
    }

    @Test fun `an unbundled question is not mapped to an unrelated older question`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        opened(dir).update { it.copy(cursors = mapOf(SceneId("s") to q("s.new-question"))) }
        assertTrue(older(dir).cursors.isEmpty())
        assertEquals(q("s.new-question"), opened(dir).book.value.cursors[SceneId("s")])
    }

    @Test fun `reopening a mirrored cursor does not write again`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        opened(dir).update { it.copy(cursors = mapOf(SceneId("s") to q("s.q1"))) }
        val file = dir.resolve("acct.json")
        val written = file.readText()
        file.setLastModified(1_000_000_000_000)
        assertEquals(q("s.q1"), opened(dir).book.value.cursors[SceneId("s")])
        assertEquals(1_000_000_000_000, file.lastModified())
        assertEquals(written, file.readText())
    }

    @Test fun `the progress file round-trips`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        val store = SceneProgressStore(dir).apply { use("ACCT") }
        store.update { it.copy(questions = mapOf(SceneQuestionId("s.q0") to QuestionProgress(QuestionStage.AwaitingReview(nov9), setOf(PhrasingId("p")))), cursors = mapOf(SceneId("s") to SceneQuestionId("s.q2"))) }
        val back = SceneProgressStore(dir).apply { use("ACCT") }.book.value
        assertEquals(store.book.value, back)
        assertTrue(dir.resolve("acct.json").exists())
    }

    @Test fun `today's card prefers a due review, then a half-done scene, then a new one`() {
        val other = scene.copy(id = SceneId("t"))
        val book = SceneProgressBook(questions = mapOf(SceneQuestionId("s.q0") to QuestionProgress(QuestionStage.AwaitingReview(nov9))))
        assertTrue(SceneCards.pick(listOf(other, scene), book, nov8) { true }!!.state is SceneCardPick.State.InProgress)
        assertEquals(SceneCardPick.State.ReviewDue, SceneCards.pick(listOf(other, scene), book, nov9) { true }!!.state)
        assertEquals(SceneId("t"), SceneCards.pick(listOf(other, scene), SceneProgressBook(), nov8) { true }!!.scene.id)
        assertNull(SceneCards.pick(listOf(scene), SceneProgressBook(), nov8) { false })
    }
    @Test fun `skip shows safety without revealing and is owed after completing other questions`() {
        val safety = LocalizedText("保持安全", "保持安全", "Stay safe")
        val q = scene.questions.toMutableList(); q[0] = q[0].copy(safetyAfterAttempt = safety)
        val fixture = scene.copy(schemaVersion = 4, questions = q)
        val dir = Files.createTempDirectory("skip-progress").toFile()
        val store = SceneProgressStore(dir).apply { use("acct") }
        val session = ScenePracticeSession(fixture, store, today = { nov8 })
        val skipped = session.currentAttempt
        assertTrue(session.skip(skipped)); assertEquals(safety, session.safetyAfterAttempt)
        assertEquals(ScenePracticeSession.QuestionPhase.Skipped, (session.phase.value as ScenePracticeSession.Phase.Practising).question)
        assertEquals(QuestionStage.New, store.book.value.progress(q0).stage)
        assertNull(session.playbackLease(skipped)); assertNull(session.askAgain(skipped))
        session.answer(skipped, "a")
        assertEquals(ScenePracticeSession.QuestionPhase.Skipped, (session.phase.value as ScenePracticeSession.Phase.Practising).question)
        session.next(skipped); assertNull(session.safetyAfterAttempt)
        assertTrue(!session.skip(skipped))
        repeat(2) { val attempt = session.currentAttempt; session.answer(attempt, "a"); session.next(attempt) }
        val summary = (session.phase.value as ScenePracticeSession.Phase.Finished).summary
        assertEquals(1, summary.pendingSkipped); assertTrue(summary.results.none { it.question.id == q0 })
        assertTrue(scene.id !in store.book.value.finishedScenes)
        val restored = SceneProgressStore(dir).apply { use("acct") }
        assertTrue(q0 in restored.book.value.skippedQuestions[scene.id].orEmpty())
        val next = ScenePracticeSession(fixture, restored, today = { nov8 })
        assertEquals(q0, next.currentQuestion?.id)
        next.answer(next.currentAttempt, "b")
        assertTrue(q0 in restored.book.value.skippedQuestions[scene.id].orEmpty())
        next.answer(next.currentAttempt, "a")
        assertTrue(q0 !in restored.book.value.skippedQuestions[scene.id].orEmpty())
    }

    @Test fun `skip cannot advance before safety and pending debt are committed`() {
        val safety = LocalizedText("安全", "安全", "Stay safe")
        val only = scene.questions.first().copy(safetyAfterAttempt = safety)
        val fixture = scene.copy(schemaVersion = 4, questions = listOf(only))
        val store = store()
        val session = ScenePracticeSession(fixture, store, today = { nov8 })
        val token = session.currentAttempt
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val observer = scope.launch {
            session.phase.collect { phase ->
                if (phase is ScenePracticeSession.Phase.Practising && phase.question is ScenePracticeSession.QuestionPhase.Skipped) {
                    session.next(token)
                }
            }
        }
        assertTrue(session.skip(token))
        assertTrue(session.phase.value is ScenePracticeSession.Phase.Practising)
        assertEquals(safety, session.safetyAfterAttempt)
        assertTrue(only.id in store.book.value.skippedQuestions[fixture.id].orEmpty())
        session.next(token)
        val summary = (session.phase.value as ScenePracticeSession.Phase.Finished).summary
        assertEquals(1, summary.pendingSkipped)
        assertTrue(fixture.id !in store.book.value.finishedScenes)
        observer.cancel(); scope.cancel()
    }

    @Test fun `skip audio cancellation switching account cannot write to the new account`() {
        val dir = Files.createTempDirectory("skip-switch-owner").toFile()
        val store = SceneProgressStore(dir).apply { use("a") }
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        val token = session.currentAttempt
        val lease = requireNotNull(session.playbackLease(token))
        lease.onInvalidated { store.use("b") }
        assertTrue(!session.skip(token))
        assertEquals("b", store.accountId)
        assertTrue(store.book.value.skippedQuestions.isEmpty())
        assertTrue(SceneProgressStore(dir).apply { use("b") }.book.value.skippedQuestions.isEmpty())
    }

    @Test fun `last question skip preserves prior entitlement and review progress`() {
        val dir = Files.createTempDirectory("skip-review").toFile()
        val store = SceneProgressStore(dir).apply { use("acct") }
        val old = QuestionProgress(QuestionStage.Reviewed, setOf(PhrasingId("s.q2.p1")), passes = 2)
        store.update { book -> book.copy(finishedScenes = setOf(scene.id), questions = scene.questions.associate { it.id to old }) }
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        repeat(2) { val attempt = session.currentAttempt; session.answer(attempt, "a"); session.next(attempt) }
        val last = session.currentAttempt; val question = requireNotNull(session.currentQuestion)
        assertTrue(session.skip(last)); assertEquals(old, store.book.value.progress(question.id))
        assertTrue(session.phase.value is ScenePracticeSession.Phase.Practising)
        session.next(last)
        assertEquals(1, (session.phase.value as ScenePracticeSession.Phase.Finished).summary.pendingSkipped)
        assertTrue(scene.id in store.book.value.finishedScenes)
        assertTrue(ScenePractice.status(scene, store.book.value, nov8) is SceneStatus.InProgress)
        val restored = SceneProgressStore(dir).apply { use("acct") }
        val next = ScenePracticeSession(scene, restored, today = { nov8 })
        assertEquals(question.id, next.currentQuestion?.id)
    }

    @Test fun `skip safety survives save failure and prior cursor remains safe`() {
        val dir = Files.createTempDirectory("skip-failure").toFile()
        val logs = mutableListOf<String>()
        val store = SceneProgressStore(dir, log = logs::add).apply { use("acct") }
        val safety = LocalizedText("安全", "安全", "Safe")
        val q = scene.questions.toMutableList(); q[0] = q[0].copy(safetyAfterAttempt = safety)
        val fixture = scene.copy(schemaVersion = 4, questions = q)
        val session = ScenePracticeSession(fixture, store, today = { nov8 })
        store.replaceFile = { _, _ -> throw java.io.IOException("test failure") }
        assertTrue(session.skip(session.currentAttempt)); assertEquals(safety, session.safetyAfterAttempt)
        assertTrue(logs.any { it.contains("not saved") })
        val reopened = SceneProgressStore(dir).apply { use("acct") }
        val resumed = ScenePracticeSession(fixture, reopened, today = { nov8 })
        assertEquals(q0, resumed.currentQuestion?.id)
    }

    @Test fun `skipped alternate route is selected on later practice and cannot create completion on another route`() {
        val label = LocalizedText("x", "x", "x")
        val first = StageRoute("first", label, label, label, listOf(scene.questions[0].id))
        val other = StageRoute("other", label, label, label, listOf(scene.questions[1].id), optional = true)
        val fixture = scene.copy(stage = SceneStage(listOf(first, other), emptyMap()))
        val store = store()
        val pass = ScenePracticeSession(fixture, store, route = other, today = { nov8 })
        assertTrue(pass.skip(pass.currentAttempt)); pass.next(pass.currentAttempt)
        assertEquals(other, ScenePractice.suggestedRoute(fixture, store.book.value, nov8))
        val otherPass = ScenePracticeSession(fixture, store, route = first, today = { nov8 })
        otherPass.answer(otherPass.currentAttempt, "a"); otherPass.next(otherPass.currentAttempt)
        assertTrue(fixture.id !in store.book.value.finishedScenes)
        assertEquals(1, (otherPass.phase.value as ScenePracticeSession.Phase.Finished).summary.pendingSkipped)
        val retry = ScenePracticeSession(fixture, store, today = { nov8 })
        assertEquals(scene.questions[1].id, retry.currentQuestion?.id)
    }

    @Test fun `old session skip cannot alter another account or a later attempt`() {
        val store = store(); val old = ScenePracticeSession(scene, store, today = { nov8 })
        val token = old.currentAttempt; store.use("other")
        val before = store.book.value
        assertTrue(!old.skip(token)); old.next(token); assertEquals(before, store.book.value)
        val active = ScenePracticeSession(scene, store, today = { nov8 })
        val first = active.currentAttempt
        assertTrue(active.skip(first)); active.next(first)
        val current = store.book.value
        assertTrue(!active.skip(first)); active.next(first)
        assertEquals(current, store.book.value)
        assertEquals(scene.questions[1].id, active.currentQuestion?.id)
    }

}
