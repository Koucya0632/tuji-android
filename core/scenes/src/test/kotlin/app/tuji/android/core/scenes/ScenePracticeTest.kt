package app.tuji.android.core.scenes

import app.tuji.android.core.model.UiLanguage
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Test

/** Scheduling, phrasing choice, per-account progress and resume — the rules tuji-ios's tests hold. */
class ScenePracticeTest {
    private fun phrasing(id: String, role: String, speed: String = "normal", ambience: Boolean = false) =
        """{"id":"$id","role":"$role","speaker":"clerk","text":"温めますか？","voice":"Aoede","speed":"$speed","ambience":$ambience,"screen":null,"audio":"$id.mp3"}"""

    /** `extra`: with the two plain review phrasings beside the hardest. */
    private fun question(id: String, extra: Boolean = true) = """
        {"id":"$id","kind":"listening","goal":{"zh-Hant":"g","zh-Hans":"g","en":"g"},
         "phrasings":[${listOfNotNull(
        phrasing("$id.p1", "first"),
        phrasing("$id.p2", "review").takeIf { extra },
        phrasing("$id.p3", "review", "fast", true),
        phrasing("$id.p4", "review").takeIf { extra },
    ).joinToString(",")}],
         "choices":[{"id":"a","text":{"zh-Hant":"a","zh-Hans":"a","en":"a"},"correct":true},
                    {"id":"b","text":{"zh-Hant":"b","zh-Hans":"b","en":"b"},"correct":false}],
         "response":{"text":"お願いします","audio":null,"voice":null},
         "explanation":{"zh-Hant":"e","zh-Hans":"e","en":"e"},"wordIds":[]}
    """.trimIndent()

    private fun sceneOf(questions: List<String>, extra: Boolean = true): PracticeScene = SceneCatalog.json.decodeFromString(
        PracticeScene.serializer(),
        """{"schemaVersion":3,"id":"s","revision":1,"destination":"japan","audience":{"primary":"travel"},"access":"free",
            "title":{"zh-Hant":"t","zh-Hans":"t","en":"t"},"summary":{"zh-Hant":"s","zh-Hans":"s","en":"s"},
            "questions":[${questions.joinToString(",") { question(it, extra) }}]}""",
    )

    private val scene = sceneOf(listOf("s.q0", "s.q1", "s.q2"))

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
            session.answer("b")
            session.answer("a")
            session.next()
        }
        val finished = session.phase.value as ScenePracticeSession.Phase.Finished
        assertEquals(SceneStatus.ReviewLater(nov9), finished.summary.status)
        assertEquals(listOf(1, 1, 1), finished.summary.results.map { it.wrongTries })
        assertEquals(3, finished.summary.dueTomorrow)
        assertTrue(store.book.value.cursors.isEmpty())
        assertEquals(SceneId("s"), store.book.value.lastSceneId)
    }

    @Test fun `quitting before the reveal reopens that 問句, from a new session on the same file`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        val first = SceneProgressStore(dir).apply { use("acct") }
        ScenePracticeSession(scene, first, today = { nov8 }).apply {
            answer("a")
            next()
        }
        val again = SceneProgressStore(dir).apply { use("acct") }
        val session = ScenePracticeSession(scene, again, today = { nov8 })
        assertEquals(1, session.currentStep?.questionIndex)
        assertEquals(2, scene.resumeNumber(again.book.value))
    }

    @Test fun `missed or hinted 問句 come first on the summary`() {
        val session = ScenePracticeSession(scene, store(), today = { nov8 })
        session.answer("a"); session.next()
        session.noteHint(); session.answer("a"); session.next()
        session.answer("b"); session.answer("a"); session.next()
        val results = (session.phase.value as ScenePracticeSession.Phase.Finished).summary.results
        assertEquals(listOf("s.q1", "s.q2", "s.q0"), results.map { it.question.id.raw })
    }

    @Test fun `the reply last said on a step is kept, and nothing is said once revealed`() {
        val session = ScenePracticeSession(scene, store(), today = { nov8 })
        val no = StageReply("no", "大丈夫です", LocalizedText("", "", ""), false, LocalizedText("", "", ""))
        val yes = StageReply("yes", "お願いします", LocalizedText("", "", ""), true, LocalizedText("", "", ""))
        session.reply(no)
        assertEquals("no", session.chosenReply(0))
        session.reply(yes)
        assertEquals("yes", session.chosenReply(0))
        session.reply(no)
        assertEquals("yes", session.chosenReply(0))
        assertNull(session.chosenReply(1))
    }

    @Test fun `what a reply put on the counter stays for the next 問句`() {
        val none = LocalizedText("", "", "")
        fun stage(background: String, vararg props: String) = StageStep(background = background, props = props.toList())
        val counter = "bg-konbini-register"
        val staged = scene.copy(stage = SceneStage(routes = emptyList(), steps = scene.questions.associate { it.id.raw to stage(counter, "prop-bento") }))
        val session = ScenePracticeSession(staged, store(), today = { nov8 })
        session.reply(StageReply("a", "a", none, false, none, show = listOf("prop-bag")))
        assertEquals(listOf("prop-bento"), session.props(stage(counter, "prop-bento")))
        session.reply(StageReply("b", "b", none, true, none, show = listOf("prop-bag")))
        assertEquals(listOf("prop-bento", "prop-bag"), session.props(stage(counter, "prop-bento")))
        assertEquals(listOf("prop-bag"), session.props(stage(counter, "prop-bag")))
        // The photo has three places, and another photo is another counter.
        assertEquals(listOf("a", "b", "c"), session.props(stage(counter, "a", "b", "c")))
        assertEquals(listOf("a"), session.props(stage("scene-bg-cafe", "a")))
    }

    @Test fun `asking again keeps the hardest phrasing for the review`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        assertEquals("s.q0.p2.mp3", session.askAgain()?.audio)
        assertEquals("s.q0.p4.mp3", session.askAgain()?.audio)
        assertEquals("s.q0.p2.mp3", session.askAgain()?.audio)
        assertEquals(
            setOf(PhrasingId("s.q0.p2"), PhrasingId("s.q0.p4")),
            store.book.value.progress(SceneQuestionId("s.q0")).usedPhrasingIds,
        )
        session.answer("a")

        val first = reviewOn(store, nov9)
        assertEquals(PracticeMode.Review, first.currentStep?.mode)
        assertEquals("s.q0.p2", first.currentStep?.phrasing?.id?.raw)
        repeat(4) { first.askAgain() }
        assertTrue(PhrasingId("s.q0.p3") !in store.book.value.progress(q0).usedPhrasingIds)
        // Asking again does not make it a miss.
        first.answer("a")
        assertEquals(1, store.book.value.progress(q0).passes)

        val last = reviewOn(store, LocalDay.of(2026, 11, 12))
        assertEquals("s.q0.p3", last.currentStep?.phrasing?.id?.raw)
        last.answer("a")
        assertEquals(QuestionStage.Reviewed, store.book.value.progress(q0).stage)
    }

    @Test fun `there is nothing to ask for when the only other way is kept for the review`() {
        val session = ScenePracticeSession(sceneOf(listOf("s.q0"), extra = false), store(), today = { nov8 })
        assertFalse(session.canAskAgain)
        assertNull(session.askAgain())
        assertFalse(session.neededHelp)
        assertTrue(ScenePracticeSession(scene, store(), today = { nov8 }).canAskAgain)
    }

    @Test fun `a miss or a hint is help, and the next 問句 starts without it`() {
        val session = ScenePracticeSession(scene, store(), today = { nov8 })
        assertFalse(session.neededHelp)
        session.noteHint()
        assertTrue(session.neededHelp)
        session.answer("a")
        assertTrue(session.neededHelp)
        session.next()
        assertFalse(session.neededHelp)
        session.answer("b")
        assertTrue(session.neededHelp)
    }

    @Test fun `the last review may ask for every phrasing left`() {
        val store = store()
        ScenePracticeSession(scene, store, today = { nov8 }).answer("a")
        reviewOn(store, nov9).answer("a")
        assertEquals("s.q0.p4.mp3", reviewOn(store, LocalDay.of(2026, 11, 12)).askAgain()?.audio)
    }

    @Test fun `a review with help or a wrong try comes back tomorrow`() {
        for (helped in listOf(true, false)) {
            val store = store()
            ScenePracticeSession(scene, store, today = { nov8 }).answer("a")
            val review = reviewOn(store, nov9)
            if (helped) review.noteHint() else review.answer("b")
            review.answer("a")
            // A hint after the answer changes nothing.
            review.noteHint()
            assertEquals(0, store.book.value.progress(q0).passes)
            assertEquals(QuestionStage.AwaitingReview(LocalDay.of(2026, 11, 10)), store.book.value.progress(q0).stage)
            while (review.phase.value is ScenePracticeSession.Phase.Practising) {
                review.next()
                review.answer("a")
            }
            val summary = (review.phase.value as ScenePracticeSession.Phase.Finished).summary
            // That one, and the two met for the first time on this pass.
            assertEquals(3, summary.dueTomorrow)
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

    @Test fun `reaching the done page marks the scene finished`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        repeat(3) {
            session.answer("a")
            session.next()
        }
        assertTrue(session.phase.value is ScenePracticeSession.Phase.Finished)
        assertEquals(setOf(SceneId("s")), store.book.value.finishedScenes)
    }

    @Test fun `quitting midway does not mark it`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        session.answer("a")
        session.next()
        assertTrue(store.book.value.finishedScenes.isEmpty())
    }

    @Test fun `answering the last 問句 without pressing next does not mark it`() {
        val store = store()
        val session = ScenePracticeSession(scene, store, today = { nov8 })
        repeat(2) {
            session.answer("a")
            session.next()
        }
        session.answer("a")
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
            session.answer("a")
            session.next()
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
        ScenePracticeSession(scene, store, today = { nov8 }).apply { answer("a"); next() }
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

    private fun session(store: SceneProgressStore, day: LocalDay = nov8, retrying: ScenePracticeSession.Summary? = null) =
        ScenePracticeSession(scene, store, retrying = retrying, today = { day })

    /** Runs the pass to its end, missing the 問句 in `missed` once. */
    private fun ScenePracticeSession.finish(vararg missed: String): ScenePracticeSession.Summary {
        while (true) {
            val question = currentQuestion ?: break
            if (question.id.raw in missed) answer("b")
            answer("a")
            next()
        }
        return (phase.value as ScenePracticeSession.Phase.Finished).summary
    }

    @Test fun `only the missed are gone over, and the score counts them in`() {
        val store = store()
        val first = session(store).finish("s.q0", "s.q2")
        assertEquals(SceneScore(1, 3), first.score)
        assertNull(first.before)
        // Understood or not, each comes back the next day.
        assertEquals(3, first.dueTomorrow)

        val retry = session(store, retrying = first)
        assertEquals(listOf(0, 2), retry.steps.map { it.questionIndex })
        val second = retry.finish("s.q2")
        assertTrue(second.isRetry)
        assertEquals(SceneScore(2, 3), second.score)
        assertEquals(1, second.before)
        assertEquals(listOf("s.q2", "s.q0", "s.q1"), second.results.map { it.question.id.raw })

        val third = session(store, retrying = second).finish()
        assertEquals(SceneScore(3, 3), third.score)
        assertTrue(third.results.none { it.canRetry })
    }

    @Test fun `going over them leaves the review where it was`() {
        val store = store()
        val first = session(store).finish("s.q0")
        val before = store.book.value
        val retry = session(store, retrying = first)
        assertTrue(store.book.value.cursors.isEmpty())
        assertEquals(listOf(PracticeMode.Rehearsal), retry.steps.map { it.mode })
        retry.finish()
        assertEquals(before, store.book.value)
    }

    @Test fun `a missed review still comes back after going over it`() {
        val store = store()
        session(store).finish()
        val review = session(store, nov9).finish("s.q1")
        assertEquals(1, review.dueTomorrow)
        assertEquals(1, session(store, nov9, review).finish().dueTomorrow)
    }

    @Test fun `the score is out of every 問句, machines too`() {
        val konbini = SceneCatalog.loadAll { java.io.File("../../app/src/main/assets/scenes", it).readText() }.scene(SceneId("konbini-checkout"))!!
        val session = ScenePracticeSession(konbini, store(), today = { nov8 })
        val total = session.position!!.second
        while (true) {
            val question = session.currentQuestion ?: break
            if (question.kind == SceneQuestion.Kind.Screen) session.finish(MachineOutcome.Paid(PaymentMethod.Cash, 0), fits = false)
            session.answer(question.correctChoice!!.id)
            session.next()
        }
        val summary = (session.phase.value as ScenePracticeSession.Phase.Finished).summary
        assertEquals(SceneScore(total - 1, total), summary.score)
        assertEquals(SceneQuestion.Kind.Screen, summary.results.first().question.kind)
    }

    @Test fun `the next pass of the same length says how the last one went`() {
        val store = store()
        session(store).finish("s.q0", "s.q1")
        assertEquals(1, session(store, nov9).finish().before)
        store.update { it.copy(lastScores = mapOf(SceneId("s") to SceneScore(1, 2))) }
        assertNull(session(store, nov9).finish().before)
    }

    @Test fun `reading the replies on a review is a hint but still understood`() {
        val store = store()
        session(store).finish()
        val review = session(store, nov9).apply { noteMeaning() }.finish()
        assertTrue(review.results.first().usedHint)
        assertEquals(0, review.dueTomorrow)
        assertEquals(1, store.book.value.progress(SceneQuestionId("s.q0")).passes)
    }

    @Test fun `a file from before scores still reads, and a score is kept`() {
        val dir = Files.createTempDirectory("scenes").toFile()
        java.io.File(dir, "acct.json").writeText("""{"questions":{},"cursors":{},"finishedScenes":["s"]}""")
        val store = SceneProgressStore(dir).apply { use("acct") }
        assertEquals(setOf(SceneId("s")), store.book.value.finishedScenes)
        assertTrue(store.book.value.lastScores.isEmpty())
        store.update { it.copy(lastScores = mapOf(SceneId("s") to SceneScore(2, 5))) }
        assertEquals(SceneScore(2, 5), SceneProgressStore(dir).apply { use("acct") }.book.value.lastScores[SceneId("s")])
    }

    @Test fun `a reply does not say what was asked before the answer`() {
        fun prompt(meaning: String, says: Boolean? = null) = LocalizedText(meaning, meaning, meaning)
            .let { StageReply("r", "r", it, true, it, says = says) }.prompt(UiLanguage.ZhHant)
        assertEquals("麻煩了", prompt("麻煩了（要加熱）"))
        assertEquals("Yes, please", prompt("Yes, please (heat it)"))
        assertEquals("請幫我加熱", prompt("請幫我加熱"))
        assertEquals("（舉手）", prompt("（舉手）"))
        assertEquals("放回去（輸送帶）", prompt("放回去（輸送帶）", says = false))
    }
}
