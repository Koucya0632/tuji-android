package app.tuji.android.scenewalk

import app.tuji.android.SceneWalkOpen
import app.tuji.android.core.model.ChatOption
import app.tuji.android.core.model.ChatTargetText
import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.SceneWalkExpressBody
import app.tuji.android.core.model.SceneWalkList
import app.tuji.android.core.model.SceneWalkMessage
import app.tuji.android.core.model.SceneWalkReplyBody
import app.tuji.android.core.model.SceneWalkStartBody
import app.tuji.android.core.model.SceneWalkState
import app.tuji.android.core.model.SceneWalkSummary
import app.tuji.android.core.model.SceneWalkTurn
import app.tuji.android.core.model.SceneWalkUserLine
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.TopicChatOffer
import app.tuji.android.core.model.TopicChatPending
import app.tuji.android.core.model.WalkPartner
import app.tuji.android.core.model.WalkSupport
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.network.ApiError
import app.tuji.android.core.network.SceneWalking
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.SceneMediaFile
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import app.tuji.android.scenewalk.SceneWalkModel.Failure
import app.tuji.android.scenewalk.SceneWalkModel.Outgoing
import app.tuji.android.scenewalk.SceneWalkModel.Phase
import app.tuji.android.scenewalk.SceneWalkModel.Work
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 走一遍 — what the screen keeps between the server's answers. iOS's
 * `SceneWalkModelTests`, plus the gaps its review found.
 *
 * Assertions are on decisions (what was sent, under which request id, which
 * supports it carried, what was read out, which failure), never on copy.
 */
class SceneWalkModelTest {

    private companion object {
        const val POLL = 1_000L
        const val KONBINI = "konbini-checkout"

        fun text(s: String) = ChatTargetText(text = s, translation = "t")

        fun ai(id: String, line: String, closing: Boolean = false) = SceneWalkMessage(
            id = id,
            kind = "ai",
            ai = SceneWalkTurn(
                line = text(line),
                options = listOf(
                    ChatOption("はい", text("はい、お願いします。")),
                    ChatOption("いいえ", text("いいえ、大丈夫です。")),
                ),
                example = text("はい、お願いします。"),
                closing = closing,
            ),
        )

        fun user(id: String, line: String, support: List<WalkSupport>) =
            SceneWalkMessage(id = id, kind = "user", user = SceneWalkUserLine(line, support))

        fun walkState(
            messages: List<SceneWalkMessage>,
            walkId: String = "walk-1",
            status: String = "active",
            pending: TopicChatPending? = null,
            assistsLeft: Int = 2,
            express: ChatTargetText? = null,
            charged: Int? = null,
        ) = SceneWalkState(
            walk = SceneWalkSummary(
                id = walkId, sceneId = KONBINI, sceneTitle = "便利商店結帳", routeId = "bento", routeTitle = "買便當", status = status,
            ),
            partner = WalkPartner.Clerk,
            intent = "買便當",
            messages = messages,
            pending = pending,
            assistsLeft = assistsLeft,
            offer = TopicChatOffer(minPoints = 1, maxPoints = 5, available = 100),
            charged = charged,
            express = express,
        )

        fun conflict(reason: String) = ApiError.Http(409, """{"error":"$reason"}""")
        fun offline() = ApiError.Transport(RuntimeException("connection lost"))
    }

    /** The server, as far as the model can tell: one walk, request ids honoured. */
    private class FakeWalks : SceneWalking {
        var state = walkState(listOf(ai("a1", "温めますか？")))
        /** What the next reads answer, one each, before `state` again. */
        val queuedReads = ArrayDeque<SceneWalkState>()
        val replyErrors = ArrayDeque<Throwable>()
        val readErrors = ArrayDeque<Throwable>()
        val startErrors = ArrayDeque<Throwable>()
        val endErrors = ArrayDeque<Throwable>()
        /** The next reply lands on the server, but its answer is lost on the way back. */
        var loseNextReplyAnswer = false
        /** The next reply's line is Moira's goodbye; the walk stays `active`, as an older server leaves it. */
        var closesNext = false
        /** The next start / reply / read waits for this before answering. */
        var startGate: CompletableDeferred<Unit>? = null
        var replyGate: CompletableDeferred<Unit>? = null
        var readGate: CompletableDeferred<Unit>? = null
        var expressGate: CompletableDeferred<Unit>? = null
        /** Whether a stop finds the request still being written. False: it had not begun, or was already done. */
        var stopFinds = true

        val starts = mutableListOf<SceneWalkStartBody>()
        val replies = mutableListOf<SceneWalkReplyBody>()
        val expresses = mutableListOf<SceneWalkExpressBody>()
        val stops = mutableListOf<String>()
        /** Request ids whose answer landed; a resend of one gets the walk back, uncharged. */
        val committed = mutableSetOf<String>()
        var charges = 0
        var reads = 0
        var ends = 0

        override suspend fun list(uiLanguage: String) = SceneWalkList(listOf(state.walk), state.offer)

        override suspend fun start(
            requestId: String,
            uiLanguage: String,
            sceneId: String,
            sceneRevision: Int,
            entry: SceneWalkEntry,
            fresh: Boolean,
        ): SceneWalkState {
            starts += SceneWalkStartBody(requestId, uiLanguage, sceneId, sceneRevision, entry, fresh)
            startGate?.let { startGate = null; it.await() }
            startErrors.removeFirstOrNull()?.let { throw it }
            if (fresh && state.walk.id == "walk-1") state = walkState(listOf(ai("b1", "いらっしゃいませ")), walkId = "walk-2")
            return state
        }

        override suspend fun read(id: String, uiLanguage: String): SceneWalkState {
            reads++
            readErrors.removeFirstOrNull()?.let { throw it }
            queuedReads.removeFirstOrNull()?.let { state = it }
            // As the server held it when asked, however late the answer arrives.
            val answer = state
            readGate?.let { readGate = null; it.await() }
            return answer
        }

        override suspend fun delete(id: String) = Unit

        override suspend fun opening(id: String, requestId: String, uiLanguage: String) = state

        override suspend fun reply(
            id: String,
            requestId: String,
            uiLanguage: String,
            text: String,
            replyTo: String,
            support: List<WalkSupport>,
        ): SceneWalkState {
            replies += SceneWalkReplyBody(requestId, uiLanguage, text, replyTo, support)
            replyGate?.let { replyGate = null; it.await() }
            if (requestId in committed) return walkState(state.messages, walkId = state.walk.id, charged = 0)
            replyErrors.removeFirstOrNull()?.let { throw it }
            val n = replies.size
            committed += requestId
            charges++
            state = walkState(
                state.messages + user("u$n", text, support) + ai("a${n + 1}", "re:$text", closing = closesNext),
                walkId = state.walk.id,
                charged = 3,
            )
            if (loseNextReplyAnswer) {
                loseNextReplyAnswer = false
                throw offline()
            }
            return state
        }

        override suspend fun express(id: String, requestId: String, uiLanguage: String, idea: String): SceneWalkState {
            expresses += SceneWalkExpressBody(requestId, uiLanguage, idea)
            expressGate?.let { expressGate = null; it.await() }
            state = walkState(
                state.messages,
                walkId = state.walk.id,
                assistsLeft = state.assistsLeft - 1,
                express = ChatTargetText("袋は要りません。", translation = "不用袋子。"),
            )
            return state
        }

        override suspend fun stop(id: String, requestId: String): Boolean {
            stops += requestId
            return stopFinds
        }

        override suspend fun end(id: String, requestId: String, uiLanguage: String): SceneWalkState {
            ends++
            endErrors.removeFirstOrNull()?.let { throw it }
            state = walkState(state.messages, walkId = state.walk.id, status = "ended")
            return state
        }
    }

    /** Writes down every line it is asked to read out. */
    private class SpeechLog : WordSpeaking {
        data class Play(val text: String, val language: TargetLanguage, val accent: String, val rate: Float)

        val plays = mutableListOf<Play>()
        var stops = 0
        override fun canSpeak(language: TargetLanguage) = true
        override suspend fun speak(text: String, language: TargetLanguage, accent: String) {
            plays += Play(text, language, accent, 1f)
        }
        override suspend fun speak(text: String, language: TargetLanguage, accent: String, rate: Float) {
            plays += Play(text, language, accent, rate)
        }
        override fun stop() {
            stops++
        }
    }

    private val fake = FakeWalks()
    private val speech = SpeechLog()
    private var balanceChanges = 0

    private val normalScene: PracticeScene by lazy {
        SceneCatalog.decode(SceneId(KONBINI)) { file -> File("src/main/assets/scenes", file).readText() }
    }

    private fun TestScope.model(open: SceneWalkOpen = SceneWalkOpen.Scene(KONBINI, SceneWalkEntry.Done),
        resolver: suspend (SceneId) -> PracticeScene? = { id -> normalScene.takeIf { it.id == id } }): SceneWalkModel {
        var ids = 0
        return SceneWalkModel(
            open = open,
            repository = fake,
            speaker = speech,
            uiLanguage = { "zh-Hant" },
            scope = this,
            makeRequestId = { "request-${++ids}" },
            pollIntervalMillis = POLL,
            resolveScene = resolver,
            balanceChanged = { balanceChanges++ },
        )
    }

    private suspend fun TestScope.ready(): SceneWalkModel = model().also {
        it.load()
        advanceUntilIdle()
    }

    private val SceneWalkModel.now get() = ui.value

    // MARK: - 進入

    @Test fun `saved walk is read then validated before showing or speaking`() = runTest {
        val m = model(SceneWalkOpen.Saved("walk-1"))
        m.load(); runCurrent()
        assertEquals(1, fake.reads)
        assertTrue(fake.starts.isEmpty())
        assertEquals(Phase.Ready, m.now.phase)
        assertEquals(normalScene.id, m.now.scene?.id)
        assertEquals("a1", m.now.latestTurn?.id)
    }

    @Test fun `saved response with a different walk id is rejected`() = runTest {
        fake.state = fake.state.copy(walk = fake.state.walk.copy(id = "other-walk"))
        val m = model(SceneWalkOpen.Saved("walk-1"))
        m.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), m.now.phase)
        assertNull(m.now.state)
        assertTrue(fake.starts.isEmpty())
        assertTrue(speech.plays.isEmpty())
    }

    @Test fun `different server partner is rejected for saved direct and refresh`() = runTest {
        fake.state = fake.state.copy(partner = WalkPartner.Manager)
        val saved = model(SceneWalkOpen.Saved("walk-1"))
        saved.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
        assertTrue(speech.plays.isEmpty())

        val direct = model()
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(speech.plays.isEmpty())

        fake.state = fake.state.copy(partner = WalkPartner.Clerk)
        val live = model(SceneWalkOpen.Saved("walk-1"))
        live.load(); runCurrent()
        assertEquals(Phase.Ready, live.now.phase)
        val spoken = speech.plays.size
        fake.queuedReads.add(fake.state.copy(partner = WalkPartner.Manager))
        live.refresh(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), live.now.phase)
        assertNull(live.now.state)
        assertEquals(spoken, speech.plays.size)
    }

    @Test fun `matching staff partner remains available`() = runTest {
        val staffScene = normalScene.copy(questions = normalScene.questions.map { q ->
            q.copy(phrasings = q.phrasings.map { it.copy(speaker = if (it.speaker == Phrasing.Speaker.Clerk) Phrasing.Speaker.Staff else it.speaker) })
        })
        assertEquals(WalkPartner.Staff, SceneWalkOffer.partner(staffScene))
        fake.state = fake.state.copy(partner = WalkPartner.Staff)
        val m = model(SceneWalkOpen.Saved("walk-1")) { staffScene }
        m.load(); runCurrent()
        assertEquals(Phase.Ready, m.now.phase)
        assertEquals(WalkPartner.Staff, m.now.state?.partner)
    }

    @Test fun `saved walk waits for catalog arrival before showing and can retry`() = runTest {
        val catalog = MutableStateFlow(SceneCatalog.empty)
        var requests = 0
        val m = model(SceneWalkOpen.Saved("walk-1")) { id ->
            SceneWalkSceneResolver.resolve(id, catalog, request = { requests++ }, allowed = { true }, timeoutMillis = 100)
        }
        val loading = launch { m.load() }
        runCurrent()
        assertEquals(1, fake.reads)
        assertNull(m.now.state)
        assertTrue(speech.plays.isEmpty())
        assertEquals(1, requests)
        catalog.value = SceneCatalog.of(listOf(normalScene))
        runCurrent(); loading.join()
        assertEquals(Phase.Ready, m.now.phase)
        assertEquals(normalScene.id, m.now.scene?.id)
        assertTrue(fake.starts.isEmpty())

        val empty = MutableStateFlow(SceneCatalog.empty)
        val retry = model(SceneWalkOpen.Saved("walk-1")) { id ->
            SceneWalkSceneResolver.resolve(id, empty, request = {}, allowed = { true }, timeoutMillis = 100)
        }
        retry.load()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), retry.now.phase)
        empty.value = SceneCatalog.of(listOf(normalScene))
        retry.load()
        assertEquals(Phase.Ready, retry.now.phase)
    }

    @Test fun `unsupported saved scenes cannot show or start again`() = runTest {
        val first = normalScene.questions.first()
        val variants = listOf(Phrasing.Speaker.Customer, Phrasing.Speaker.Lifeguard, Phrasing.Speaker.Manager, Phrasing.Speaker.Supervisor, Phrasing.Speaker.Guest, Phrasing.Speaker.Tutor, Phrasing.Speaker.HeadTenant, Phrasing.Speaker.Coworker, Phrasing.Speaker.StationStaff, Phrasing.Speaker.Driver, Phrasing.Speaker.Announcement, Phrasing.Speaker.Teacher, Phrasing.Speaker.SeniorColleague).map { speaker ->
            val question = first.copy(phrasings = first.phrasings.map { it.copy(speaker = speaker) })
            normalScene.copy(schemaVersion = 4, questions = listOf(question))
        } + normalScene.copy(schemaVersion = 5) + normalScene.copy(destination = app.tuji.android.core.model.Destination.AUSTRALIA) +
            normalScene.copy(media = SceneMedia(missing = listOf(SceneMediaFile("x.mp3", "a".repeat(64) + ".mp3", 1))))
        for (scene in variants) {
            val m = model(SceneWalkOpen.Saved("walk-1")) { scene }
            m.load(); runCurrent()
            assertEquals(Phase.Failed(Failure.SceneUnavailable), m.now.phase)
            assertNull(m.now.state)
            m.walkAgain()
            assertTrue(fake.starts.isEmpty())
        }
        assertTrue(speech.plays.isEmpty())
    }

    @Test fun `manager scene fails direct and again even when mixed with ordinary speakers`() = runTest {
        val first = normalScene.questions.first()
        val manager = first.copy(phrasings = first.phrasings.map { it.copy(speaker = Phrasing.Speaker.Manager) })
        val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, manager))
        val direct = model { mixed }
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(fake.starts.isEmpty())
        var resolved = normalScene
        val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
        saved.load(); runCurrent(); saved.end()
        resolved = mixed
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `supervisor scene fails direct and again even when mixed with ordinary speakers`() = runTest {
        val first = normalScene.questions.first()
        val next = normalScene.questions[1]
        val supervisor = next.copy(phrasings = next.phrasings.map { it.copy(speaker = Phrasing.Speaker.Supervisor) })
        val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, supervisor))
        val direct = model { mixed }
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(fake.starts.isEmpty())
        var resolved = normalScene
        val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
        saved.load(); runCurrent(); saved.end()
        resolved = mixed
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `guest scene fails direct and again even when mixed with ordinary speakers`() = runTest {
        val first = normalScene.questions.first()
        val next = normalScene.questions[1]
        val guest = next.copy(phrasings = next.phrasings.map { it.copy(speaker = Phrasing.Speaker.Guest) })
        val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, guest))
        val direct = model { mixed }
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(fake.starts.isEmpty())
        var resolved = normalScene
        val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
        saved.load(); runCurrent(); saved.end()
        resolved = mixed
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `tutor scene fails direct and again even when mixed with ordinary speakers`() = runTest {
        val first = normalScene.questions.first()
        val next = normalScene.questions[1]
        val tutor = next.copy(phrasings = next.phrasings.map { it.copy(speaker = Phrasing.Speaker.Tutor) })
        val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, tutor))
        val direct = model { mixed }
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(fake.starts.isEmpty())
        var resolved = normalScene
        val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
        saved.load(); runCurrent(); saved.end()
        resolved = mixed
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `headTenant scene fails direct and again even when mixed with ordinary speakers`() = runTest {
        val first = normalScene.questions.first()
        val next = normalScene.questions[1]
        val headTenant = next.copy(phrasings = next.phrasings.map { it.copy(speaker = Phrasing.Speaker.HeadTenant) })
        val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, headTenant))
        val direct = model { mixed }
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(fake.starts.isEmpty())
        var resolved = normalScene
        val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
        saved.load(); runCurrent(); saved.end()
        resolved = mixed
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `coworker scene fails direct and again even when mixed with ordinary speakers`() = runTest {
        val first = normalScene.questions.first()
        val next = normalScene.questions[1]
        val coworker = next.copy(phrasings = next.phrasings.map { it.copy(speaker = Phrasing.Speaker.Coworker) })
        val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, coworker))
        val direct = model { mixed }
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(fake.starts.isEmpty())
        var resolved = normalScene
        val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
        saved.load(); runCurrent(); saved.end()
        resolved = mixed
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `stationStaff scene fails direct and again even when mixed with ordinary speakers`() = runTest {
        val first = normalScene.questions.first()
        val next = normalScene.questions[1]
        val stationStaff = next.copy(phrasings = next.phrasings.map { it.copy(speaker = Phrasing.Speaker.StationStaff) })
        val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, stationStaff))
        val direct = model { mixed }
        direct.load(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(fake.starts.isEmpty())
        var resolved = normalScene
        val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
        saved.load(); runCurrent(); saved.end()
        resolved = mixed
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `driver and announcement mixed scenes fail direct and again`() = runTest {
        for (speaker in listOf(Phrasing.Speaker.Driver, Phrasing.Speaker.Announcement)) {
            val first = normalScene.questions.first()
            val next = normalScene.questions[1]
            val other = next.copy(phrasings = next.phrasings.map { it.copy(speaker = speaker) })
            val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, other))
            val direct = model { mixed }
            direct.load(); runCurrent()
            assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
            assertNull(direct.now.state)
            assertTrue(fake.starts.isEmpty())
            var resolved = normalScene
            val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
            saved.load(); runCurrent(); saved.end()
            resolved = mixed
            saved.walkAgain(); runCurrent()
            assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
            assertNull(saved.now.state)
            assertTrue(fake.starts.isEmpty())
        }
    }

    @Test fun `teacher and seniorColleague mixed scenes fail direct and again`() = runTest {
        for (speaker in listOf(Phrasing.Speaker.Teacher, Phrasing.Speaker.SeniorColleague)) {
            val first = normalScene.questions.first()
            val next = normalScene.questions[1]
            val other = next.copy(phrasings = next.phrasings.map { it.copy(speaker = speaker) })
            val mixed = normalScene.copy(schemaVersion = 4, questions = listOf(first, other))
            val direct = model { mixed }
            direct.load(); runCurrent()
            assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
            assertNull(direct.now.state)
            assertTrue(fake.starts.isEmpty())
            var resolved = normalScene
            val saved = model(SceneWalkOpen.Saved("walk-1")) { resolved }
            saved.load(); runCurrent(); saved.end()
            resolved = mixed
            saved.walkAgain(); runCurrent()
            assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
            assertNull(saved.now.state)
            assertTrue(fake.starts.isEmpty())
        }
    }

    @Test fun `unknown speaker fails decoding and missing direct entry never starts backend`() = runTest {
        val asset = File("src/main/assets/scenes/$KONBINI.json").readText()
        org.junit.Assert.assertThrows(Exception::class.java) {
            SceneCatalog.decode(SceneId(KONBINI)) { asset.replaceFirst("\"speaker\": \"clerk\"", "\"speaker\": \"unknown\"") }
        }
        val m = model(resolver = { null })
        m.load()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), m.now.phase)
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `changed scene from server is rejected and again revalidates`() = runTest {
        var allowed = true
        val m = model(SceneWalkOpen.Saved("walk-1")) { if (allowed) normalScene else null }
        m.load(); runCurrent()
        m.end()
        allowed = false
        m.walkAgain()
        assertTrue(fake.starts.isEmpty())
        assertEquals(Phase.Failed(Failure.SceneUnavailable), m.now.phase)
        assertNull(m.now.state)

        val valid = model(SceneWalkOpen.Saved("walk-1"))
        valid.load(); runCurrent()
        fake.queuedReads.add(fake.state.copy(walk = fake.state.walk.copy(sceneId = "different-scene")))
        valid.refresh()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), valid.now.phase)
        assertNull(valid.now.state)
        valid.walkAgain()
        assertTrue(fake.starts.isEmpty())
    }

    @Test fun `entry and again reject a changed scene returned from start`() = runTest {
        fake.state = fake.state.copy(walk = fake.state.walk.copy(sceneId = "wrong-scene"))
        val direct = model()
        direct.load(); runCurrent()
        assertEquals(1, fake.starts.size)
        assertEquals(Phase.Failed(Failure.SceneUnavailable), direct.now.phase)
        assertNull(direct.now.state)
        assertTrue(speech.plays.isEmpty())

        fake.state = walkState(listOf(ai("a1", "line")))
        val saved = model(SceneWalkOpen.Saved("walk-1"))
        saved.load(); runCurrent()
        saved.end()
        val spokenBefore = speech.plays.size
        fake.state = fake.state.copy(walk = fake.state.walk.copy(id = "walk-other", sceneId = "wrong-scene"))
        saved.walkAgain(); runCurrent()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), saved.now.phase)
        assertNull(saved.now.state)
        assertEquals(spokenBefore, speech.plays.size)
    }

    @Test fun `again does not start if state becomes invalid while resolver waits`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val m = model(SceneWalkOpen.Saved("walk-1")) {
            calls++
            if (calls > 1) gate.await()
            normalScene
        }
        m.load(); runCurrent(); m.end()
        val again = launch { m.walkAgain() }
        runCurrent()
        fake.queuedReads.add(fake.state.copy(walk = fake.state.walk.copy(sceneId = "changed")))
        m.refresh()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), m.now.phase)
        gate.complete(Unit); again.join(); runCurrent()
        assertTrue(fake.starts.isEmpty())
        assertNull(m.now.state)
        assertNull(m.now.scene)
    }

    @Test fun `load from an entry resumes instead of starting fresh`() = runTest {
        val model = model(SceneWalkOpen.Scene(KONBINI, SceneWalkEntry.Done))
        model.load()
        assertEquals(1, fake.starts.size)
        assertEquals(false, fake.starts.first().fresh)
        assertEquals(SceneWalkEntry.Done, fake.starts.first().entry)
        assertEquals(KONBINI, fake.starts.first().sceneId)
        assertEquals(Phase.Ready, model.now.phase)
        assertEquals("a1", model.now.latestTurn?.id)
    }

    @Test fun `walk again starts fresh`() = runTest {
        val model = ready()
        model.end()
        assertTrue(model.now.isEnded)
        model.walkAgain()
        assertEquals(listOf(false, true), fake.starts.map { it.fresh })
        assertEquals(SceneWalkEntry.Again, fake.starts.last().entry)
        assertEquals(KONBINI, fake.starts.last().sceneId)
        assertEquals("walk-2", model.now.state?.walk?.id)
        assertFalse(model.now.isEnded)
    }

    @Test fun `a start the server refuses for this scene says so`() = runTest {
        fake.startErrors += ApiError.Http(404, """{"error":"scene_unavailable"}""")
        val model = model()
        model.load()
        assertEquals(Phase.Failed(Failure.SceneUnavailable), model.now.phase)
        // A walk that is gone, or the feature switched off, is not the scene's fault.
        assertEquals(Failure.Unavailable, SceneWalkModel.failure(ApiError.Http(404, """{"error":"chat_not_found"}""")))
        assertEquals(Failure.Unavailable, SceneWalkModel.failure(ApiError.Http(404, """{"error":"credits_disabled"}""")))
        // The next try loads again.
        model.load()
        assertEquals(Phase.Ready, model.now.phase)
    }

    // MARK: - 輔助

    @Test fun `support carries what this line used`() = runTest {
        val model = ready()
        model.toggleSubtitles()
        model.playSlow()
        val option = model.now.latestTurn!!.ai!!.options.first()
        model.choose(option)
        advanceUntilIdle()
        val sent = fake.replies.single()
        assertEquals("はい、お願いします。", sent.text)
        assertEquals("a1", sent.replyTo)
        assertEquals(listOf(WalkSupport.Subtitles, WalkSupport.Slow, WalkSupport.Option), sent.support)
        assertTrue(SpeechLog.Play("温めますか？", TargetLanguage.JA, "jp", 0.6f) in speech.plays)
        // The kept balance on the entry rows is behind now.
        assertEquals(1, balanceChanges)
    }

    @Test fun `a new line clears support and hides subtitles`() = runTest {
        val model = ready()
        model.toggleSubtitles()
        model.showExample()
        model.playSlow()
        assertEquals(setOf(WalkSupport.Subtitles, WalkSupport.Example, WalkSupport.Slow), model.now.used)
        assertTrue(model.now.subtitlesShown)
        assertTrue(model.now.exampleShown)
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertNull(model.now.outgoing)
        assertEquals("a2", model.now.latestTurn?.id)
        assertTrue(model.now.used.isEmpty())
        assertFalse(model.now.subtitlesShown)
        assertFalse(model.now.exampleShown)
        // The next answer carries nothing from the line before.
        model.setDraft("お願いします")
        model.send()
        advanceUntilIdle()
        assertEquals(
            listOf(listOf(WalkSupport.Subtitles, WalkSupport.Slow, WalkSupport.Example), emptyList()),
            fake.replies.map { it.support },
        )
    }

    @Test fun `replay is not a support`() = runTest {
        val model = ready()
        model.replay()
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals(1, fake.replies.size)
        assertTrue(fake.replies.single().support.isEmpty())
        assertTrue(model.now.used.isEmpty())
    }

    @Test fun `ask again sends the Japanese line and again`() = runTest {
        val model = ready()
        model.toggleSubtitles()
        model.askAgain()
        advanceUntilIdle()
        val sent = fake.replies.single()
        assertEquals("すみません、もう一度お願いします", sent.text)
        assertEquals(listOf(WalkSupport.Subtitles, WalkSupport.Again), sent.support)
    }

    @Test fun `express fills the draft and counts for the line`() = runTest {
        val model = ready()
        model.express("不要袋子")
        assertEquals(1, fake.expresses.size)
        assertEquals("袋は要りません。", model.now.draft)
        assertEquals(setOf(WalkSupport.Express), model.now.used)
        // Nothing is sent for the person.
        assertTrue(fake.replies.isEmpty())
        model.send()
        advanceUntilIdle()
        assertEquals(listOf(WalkSupport.Express), fake.replies.single().support)
    }

    // MARK: - 念

    @Test fun `each new line is spoken once`() = runTest {
        val model = ready()
        assertEquals(listOf(SpeechLog.Play("温めますか？", TargetLanguage.JA, "jp", 1f)), speech.plays)
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals(listOf("温めますか？", "re:はい"), speech.plays.map { it.text })
        // Reading the same walk again says nothing new.
        model.refresh()
        advanceUntilIdle()
        assertEquals(listOf("温めますか？", "re:はい"), speech.plays.map { it.text })
    }

    // MARK: - 送出、重送、停止

    @Test fun `a lost reply is resent with the same request id`() = runTest {
        val model = ready()
        fake.replyErrors += offline()
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals(Outgoing.Status.Failed(Failure.Offline), model.now.outgoing?.status)
        assertEquals("はい", model.now.outgoing?.text)
        assertEquals(Phase.Ready, model.now.phase)
        model.retryOutgoing()
        advanceUntilIdle()
        assertEquals(listOf("request-2", "request-2"), fake.replies.map { it.requestId })
        assertNull(model.now.outgoing)
        assertEquals("a3", model.now.latestTurn?.id)
    }

    @Test fun `an answer that landed but whose reply was lost is not charged again`() = runTest {
        val model = ready()
        fake.loseNextReplyAnswer = true
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals(Outgoing.Status.Failed(Failure.Offline), model.now.outgoing?.status)
        model.retryOutgoing()
        advanceUntilIdle()
        assertEquals(listOf("request-2", "request-2"), fake.replies.map { it.requestId })
        assertEquals(1, fake.charges)
        assertEquals(1, model.now.state!!.messages.count { it.kind == "user" })
        assertNull(model.now.outgoing)
        assertEquals("a2", model.now.latestTurn?.id)
    }

    @Test fun `a resend keeps its request id and text, and adds what was used since`() = runTest {
        val model = ready()
        model.toggleSubtitles()
        fake.replyErrors += offline()
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals(listOf(WalkSupport.Subtitles), model.now.outgoing?.support)
        // Listening again slowly before sending again counts for this answer too.
        model.playSlow()
        model.retryOutgoing()
        advanceUntilIdle()
        val (first, again) = fake.replies
        assertEquals(first.requestId, again.requestId)
        assertEquals(first.text, again.text)
        assertEquals(first.replyTo, again.replyTo)
        assertEquals(listOf(WalkSupport.Subtitles, WalkSupport.Slow), again.support)
    }

    @Test fun `a charged reply found by polling tells the entry rows, and so does an end`() = runTest {
        // Relaunched into a reply being written; it lands while polling.
        val waiting = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("earlier", "reply", "はい"))
        val landed = walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        fake.queuedReads += listOf(waiting, landed)
        val model = model(SceneWalkOpen.Saved("walk-1"))
        model.load()
        advanceUntilIdle()
        assertEquals("a2", model.now.latestTurn?.id)
        assertEquals(1, balanceChanges)
        // Reading the same walk again is not another charge.
        model.refresh()
        advanceUntilIdle()
        assertEquals(1, balanceChanges)
        model.end()
        assertEquals(2, balanceChanges)
    }

    @Test fun `a stop that loses to the reply still tells the entry rows`() = runTest {
        val model = ready()
        fake.replyGate = CompletableDeferred()
        model.setDraft("はい")
        model.send()
        runCurrent()
        // The server committed (and charged) it before the stop arrived.
        fake.state = walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        model.stop()
        advanceUntilIdle()
        assertNull(model.now.outgoing)
        assertEquals("a2", model.now.latestTurn?.id)
        assertEquals(1, balanceChanges)
    }

    @Test fun `stop, then send again under the same request id`() = runTest {
        val model = ready()
        fake.replyGate = CompletableDeferred()
        model.setDraft("はい")
        model.send()
        runCurrent()
        assertEquals(Outgoing.Status.Sending, model.now.outgoing?.status)
        model.stop()
        assertEquals(listOf("request-2"), fake.stops)
        assertEquals(Outgoing.Status.Stopped, model.now.outgoing?.status)
        advanceUntilIdle()
        // Nothing landed: it stays stopped, to send again.
        assertEquals(Outgoing.Status.Stopped, model.now.outgoing?.status)
        model.retryOutgoing()
        advanceUntilIdle()
        assertEquals(listOf("request-2", "request-2"), fake.replies.map { it.requestId })
        assertNull(model.now.outgoing)
        assertEquals(1, fake.charges)
    }

    @Test fun `a stop that gets there before the reply begins reads again, and finds the reply that landed`() = runTest {
        val model = ready()
        fake.replyGate = CompletableDeferred()
        model.setDraft("はい")
        model.send()
        runCurrent()
        // The server had not begun the reply yet: there was nothing to stop. It
        // begins after the stop, lands and is charged.
        fake.stopFinds = false
        val landed = walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        fake.queuedReads += listOf(fake.state, landed)
        val readsBefore = fake.reads
        model.stop()
        advanceUntilIdle()
        assertEquals(readsBefore + 2, fake.reads)
        // Not 「已停止，這則沒有送到」 over an answer that was charged.
        assertNull(model.now.outgoing)
        assertEquals("a2", model.now.latestTurn?.id)
        assertEquals(1, balanceChanges)
    }

    @Test fun `a stop the server confirms is read once`() = runTest {
        val model = ready()
        fake.replyGate = CompletableDeferred()
        model.setDraft("はい")
        model.send()
        runCurrent()
        val readsBefore = fake.reads
        model.stop()
        advanceUntilIdle()
        assertEquals(readsBefore + 1, fake.reads)
        assertEquals(Outgoing.Status.Stopped, model.now.outgoing?.status)
    }

    @Test fun `not enough points keeps the walk open`() = runTest {
        val model = ready()
        fake.replyErrors += conflict("insufficient_credits")
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals(Outgoing.Status.Failed(Failure.InsufficientPoints), model.now.outgoing?.status)
        assertEquals(Phase.Ready, model.now.phase)
        assertFalse(model.now.isEnded)
        assertEquals("a1", model.now.latestTurn?.id)
        // The entry rows stop offering a walk this balance cannot pay for.
        assertEquals(1, balanceChanges)
        model.end()
        assertEquals(1, fake.ends)
        assertTrue(model.now.isEnded)
        assertNull(model.now.outgoing)
    }

    @Test fun `a busy walk is read again and the answer stays to send again`() = runTest {
        val model = ready()
        fake.replyErrors += conflict("chat_busy")
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertTrue(fake.reads >= 1)
        assertEquals(Phase.Ready, model.now.phase)
        // The person never pressed 停止: it did not get there.
        assertEquals(Outgoing.Status.Failed(Failure.Undelivered), model.now.outgoing?.status)
        model.retryOutgoing()
        advanceUntilIdle()
        assertEquals(listOf("request-2", "request-2"), fake.replies.map { it.requestId })
        assertNull(model.now.outgoing)
        assertEquals("a3", model.now.latestTurn?.id)
    }

    @Test fun `an outdated answer goes back to the draft and answering waits for the read`() = runTest {
        val model = ready()
        fake.replyErrors += conflict("message_outdated")
        // Moira's line moved on elsewhere; the read that follows shows it.
        val movedOn = walkState(listOf(ai("a1", "温めますか？"), user("u0", "いいえ", emptyList()), ai("a9", "袋はご利用ですか？")))
        fake.queuedReads += movedOn
        val gate = CompletableDeferred<Unit>().also { fake.readGate = it }
        model.setDraft("はい")
        model.send()
        runCurrent()
        assertNull(model.now.outgoing)
        assertEquals("はい", model.now.draft)
        assertFalse(model.now.canAnswer)
        model.send()
        runCurrent()
        assertEquals(1, fake.replies.size)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals("a9", model.now.latestTurn?.id)
        assertTrue(model.now.canAnswer)
        assertEquals("はい", model.now.draft)

        // A tapped 回應 belonged to the old line: it does not come back as a draft.
        model.setDraft("")
        fake.replyErrors += conflict("request_stale")
        model.choose(model.now.latestTurn!!.ai!!.options.first())
        advanceUntilIdle()
        assertNull(model.now.outgoing)
        assertEquals("", model.now.draft)
    }

    @Test fun `an outdated refusal gives a typed answer back only on its first send`() = runTest {
        val model = ready()
        // First send: nothing under this request id can have landed, so the text comes back.
        fake.replyErrors += conflict("message_outdated")
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertNull(model.now.outgoing)
        assertEquals("はい", model.now.draft)

        // A resend may have landed between the server's two reads: its text
        // back in the field would be sent, and charged, a second time.
        fake.replyErrors += offline()
        model.send()
        advanceUntilIdle()
        assertEquals(Outgoing.Status.Failed(Failure.Offline), model.now.outgoing?.status)
        assertEquals("", model.now.draft)
        fake.replyErrors += conflict("message_outdated")
        model.retryOutgoing()
        advanceUntilIdle()
        assertNull(model.now.outgoing)
        assertEquals("", model.now.draft)
    }

    @Test fun `an adopted reply is a resend, so an outdated refusal does not refill the field`() = runTest {
        fake.state = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("earlier", "reply", "はい"))
        val model = model(SceneWalkOpen.Scene(KONBINI, SceneWalkEntry.Detail))
        model.load()
        fake.state = walkState(listOf(ai("a1", "温めますか？")))
        model.stop()
        advanceUntilIdle()
        assertEquals(Outgoing.Status.Stopped, model.now.outgoing?.status)
        fake.replyErrors += conflict("message_outdated")
        model.retryOutgoing()
        advanceUntilIdle()
        assertEquals("earlier", fake.replies.single().requestId)
        assertNull(model.now.outgoing)
        assertEquals("", model.now.draft)
    }

    @Test fun `a closing line ends the walk`() = runTest {
        val model = ready()
        fake.closesNext = true
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals(true, model.now.state?.walk?.isActive)
        assertTrue(model.now.isEnded)
        // No answer goes under Moira's goodbye.
        model.setDraft("まだ")
        model.send()
        model.askAgain()
        advanceUntilIdle()
        assertEquals(1, fake.replies.size)
    }

    // MARK: - 輪詢、重開

    @Test fun `a pending reply after relaunch is polled`() = runTest {
        val waiting = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("earlier", "reply", "はい"))
        val landed = walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        fake.queuedReads += listOf(waiting, waiting, landed)
        val model = model(SceneWalkOpen.Saved("walk-1"))
        model.load()
        advanceUntilIdle()
        assertTrue(fake.starts.isEmpty())
        assertEquals(3, fake.reads)
        assertNull(model.now.state?.pending)
        assertEquals("a2", model.now.latestTurn?.id)
        assertNull(model.now.outgoing)
        // Two waits of the poll interval between the three reads.
        assertEquals(2 * POLL, testScheduler.currentTime)
    }

    @Test fun `a relaunch into a pending reply shows it waiting and can stop it`() = runTest {
        fake.state = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("earlier", "reply", "はい"))
        val model = model(SceneWalkOpen.Scene(KONBINI, SceneWalkEntry.Detail))
        model.load()
        assertEquals(false, fake.starts.single().fresh)
        assertEquals(Outgoing("earlier", "はい", emptyList(), "a1", Outgoing.Status.Sending, resent = true), model.now.outgoing)
        assertTrue(model.now.isWriting)
        assertFalse(model.now.canAnswer)
        // 停止 reaches the request the server is writing.
        fake.state = walkState(listOf(ai("a1", "温めますか？")))
        model.stop()
        assertEquals(listOf("earlier"), fake.stops)
        advanceUntilIdle()
        assertEquals(Outgoing.Status.Stopped, model.now.outgoing?.status)
        // And it goes again as itself.
        model.retryOutgoing()
        advanceUntilIdle()
        assertEquals("earlier", fake.replies.single().requestId)
        assertEquals("はい", fake.replies.single().text)
        assertNull(model.now.outgoing)
    }

    /** Relaunched into [text] being written, stopped, and sent again: what the resend carried. */
    private suspend fun TestScope.adoptedThenResent(text: String): List<WalkSupport> {
        fake.state = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("earlier", "reply", text))
        val model = model(SceneWalkOpen.Scene(KONBINI, SceneWalkEntry.Detail))
        model.load()
        fake.state = walkState(listOf(ai("a1", "温めますか？")))
        model.stop()
        advanceUntilIdle()
        model.retryOutgoing()
        advanceUntilIdle()
        assertEquals("earlier", fake.replies.single().requestId)
        return fake.replies.single().support
    }

    @Test fun `an adopted 請再說一次 goes again with again`() = runTest {
        // Without it the server would judge 「すみません…」 as an answer to the 問句, and count a miss.
        assertEquals(listOf(WalkSupport.Again), adoptedThenResent(SceneWalkModel.AGAIN_TEXT))
    }

    @Test fun `an adopted 回應 goes again with option`() = runTest {
        assertEquals(listOf(WalkSupport.Option), adoptedThenResent("はい、お願いします。"))
    }

    @Test fun `a pending reply that vanishes without a new line did not get there`() = runTest {
        val waiting = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("earlier", "reply", "はい"))
        fake.queuedReads += listOf(waiting, waiting, walkState(listOf(ai("a1", "温めますか？"))))
        val model = model(SceneWalkOpen.Saved("walk-1"))
        model.load()
        advanceUntilIdle()
        assertNull(model.now.state?.pending)
        // Not 停止: the person never pressed it.
        assertEquals(Outgoing.Status.Failed(Failure.Undelivered), model.now.outgoing?.status)
        assertEquals("はい", model.now.outgoing?.text)
    }

    @Test fun `polling outlasts the server's pending expiry and refresh takes it up again`() = runTest {
        fake.state = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("other", "opening"))
        val model = model(SceneWalkOpen.Saved("walk-1"))
        model.load()
        advanceTimeBy(150_000)
        val readsAtExpiry = fake.reads
        advanceTimeBy(10_000)
        // Still asking after the server's 150 s expiry.
        assertTrue(fake.reads > readsAtExpiry)
        advanceUntilIdle()
        val readsWhenDone = fake.reads
        assertTrue(model.now.isWriting)
        // Back in front: read again, and wait again while it is still being written.
        val landed = walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        fake.queuedReads += listOf(fake.state, fake.state, landed)
        model.refresh()
        advanceUntilIdle()
        assertEquals(readsWhenDone + 3, fake.reads)
        assertEquals("a2", model.now.latestTurn?.id)
        assertFalse(model.now.isWriting)
    }

    @Test fun `refresh waits again even when its own read fails`() = runTest {
        fake.state = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("other", "opening"))
        val model = model(SceneWalkOpen.Saved("walk-1"))
        model.load()
        advanceUntilIdle()
        assertTrue(model.now.isWriting)
        fake.readErrors += offline()
        fake.queuedReads += walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        model.refresh()
        advanceUntilIdle()
        assertEquals("a2", model.now.latestTurn?.id)
        assertFalse(model.now.isWriting)
    }

    @Test fun `a late read never moves the line back`() = runTest {
        val model = ready()
        // A read that left before the answer landed, and comes back after it.
        fake.readGate = CompletableDeferred()
        val gate = fake.readGate!!
        launch { model.refresh() }
        runCurrent()
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        assertEquals("a2", model.now.latestTurn?.id)
        model.toggleSubtitles()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals("a2", model.now.latestTurn?.id)
        assertEquals(setOf(WalkSupport.Subtitles), model.now.used)
        assertTrue(model.now.subtitlesShown)
        assertEquals(listOf("温めますか？", "re:はい"), speech.plays.map { it.text })
    }

    @Test fun `a late read never reopens an ended walk`() = runTest {
        val model = ready()
        fake.readGate = CompletableDeferred()
        val gate = fake.readGate!!
        launch { model.refresh() }
        runCurrent()
        model.end()
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(model.now.isEnded)
    }

    // MARK: - 結束、再走一遍、離開

    @Test fun `a lost answer to walk again is asked again under its request id`() = runTest {
        val model = ready()
        model.end()
        fake.startErrors += offline()
        model.walkAgain()
        assertEquals(Failure.Offline, model.now.actionFailure)
        assertEquals("walk-1", model.now.state?.walk?.id)
        model.walkAgain()
        val agains = fake.starts.filter { it.fresh }
        assertEquals(2, agains.size)
        assertEquals(agains[0].requestId, agains[1].requestId)
        assertEquals("walk-2", model.now.state?.walk?.id)
        assertNull(model.now.actionFailure)
    }

    @Test fun `a failed end can be dismissed`() = runTest {
        val model = ready()
        fake.endErrors += offline()
        model.end()
        assertEquals(Failure.Offline, model.now.actionFailure)
        assertFalse(model.now.isEnded)
        model.clearActionFailure()
        assertNull(model.now.actionFailure)
    }

    @Test fun `a failed end keeps the answer and the out-of-points state`() = runTest {
        val model = ready()
        fake.replyErrors += conflict("insufficient_credits")
        model.setDraft("はい")
        model.send()
        advanceUntilIdle()
        fake.endErrors += offline()
        model.end()
        assertFalse(model.now.isEnded)
        // Still out of points: the replies do not come back, to be refused again.
        assertEquals(Outgoing("request-2", "はい", emptyList(), "a1", Outgoing.Status.Failed(Failure.InsufficientPoints)), model.now.outgoing)
        assertTrue(SceneWalkLook.outOfPoints(model.now))
        model.end()
        assertTrue(model.now.isEnded)
        assertNull(model.now.outgoing)
    }

    @Test fun `an answer on its way is let go only once the end goes through`() = runTest {
        val model = ready()
        val gate = CompletableDeferred<Unit>().also { fake.replyGate = it }
        model.setDraft("はい")
        model.send()
        runCurrent()
        fake.endErrors += offline()
        model.end()
        assertEquals("はい", model.now.outgoing?.text)
        // Not ended: the answer was still on its way, and lands.
        gate.complete(Unit)
        advanceUntilIdle()
        assertNull(model.now.outgoing)
        assertEquals("a2", model.now.latestTurn?.id)
    }

    @Test fun `結束 while 幫我表達 is on its way ends once it is back`() = runTest {
        val model = ready()
        val gate = CompletableDeferred<Unit>().also { fake.expressGate = it }
        launch { model.express("不要袋子") }
        runCurrent()
        assertEquals(Work.Express, model.now.work)
        launch { model.end() }
        runCurrent()
        assertEquals(0, fake.ends)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, fake.ends)
        assertTrue(model.now.isEnded)
    }

    @Test fun `an end waiting on 再走一遍 does not end the new walk`() = runTest {
        val model = ready()
        model.end()
        val gate = CompletableDeferred<Unit>().also { fake.startGate = it }
        launch { model.walkAgain() }
        runCurrent()
        assertEquals(Work.Starting, model.now.work)
        launch { model.end() }
        runCurrent()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, fake.ends)
        assertEquals("walk-2", model.now.state?.walk?.id)
        assertFalse(model.now.isEnded)
    }

    @Test fun `leaving silences Moira, even for an opening that arrives late`() = runTest {
        val model = ready()
        model.end()
        fake.startGate = CompletableDeferred()
        val gate = fake.startGate!!
        launch { model.walkAgain() }
        runCurrent()
        model.leave()
        assertTrue(speech.stops >= 1)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("温めますか？"), speech.plays.map { it.text })
        assertNull(model.now.work)
    }

    @Test fun `leaving while the walk opens says nothing`() = runTest {
        fake.startGate = CompletableDeferred()
        val gate = fake.startGate!!
        val model = model()
        launch { model.load() }
        runCurrent()
        assertEquals(1, fake.starts.size)
        model.leave()
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(speech.plays.isEmpty())
        // Not stuck loading: the next visit loads again.
        assertEquals(Phase.Idle, model.now.phase)
    }

    @Test fun `a new line read after leaving is not said`() = runTest {
        val model = ready()
        val gate = CompletableDeferred<Unit>().also { fake.readGate = it }
        fake.queuedReads += walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        launch { model.refresh() }
        runCurrent()
        model.leave()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals("a2", model.now.latestTurn?.id)
        assertEquals(listOf("温めますか？"), speech.plays.map { it.text })
    }

    @Test fun `coming back after leaving during the first load loads and speaks`() = runTest {
        fake.startGate = CompletableDeferred()
        val gate = fake.startGate!!
        val model = model()
        launch { model.load() }
        runCurrent()
        model.leave()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(Phase.Idle, model.now.phase)
        // Back in front (ON_START): nothing had loaded, so it loads now, and Moira speaks.
        model.refresh()
        advanceUntilIdle()
        assertEquals(2, fake.starts.size)
        assertEquals(Phase.Ready, model.now.phase)
        assertEquals(listOf("温めますか？"), speech.plays.map { it.text })
    }

    @Test fun `loading again after leaving during the first load speaks`() = runTest {
        fake.startGate = CompletableDeferred()
        val gate = fake.startGate!!
        val model = model()
        launch { model.load() }
        runCurrent()
        model.leave()
        gate.complete(Unit)
        advanceUntilIdle()
        model.load()
        advanceUntilIdle()
        assertEquals(Phase.Ready, model.now.phase)
        assertEquals(listOf("温めますか？"), speech.plays.map { it.text })
    }

    @Test fun `the same model loaded again after leaving speaks and waits again`() = runTest {
        val model = ready()
        model.leave()
        val waiting = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("earlier", "reply", "はい"))
        val landed = walkState(listOf(ai("a1", "温めますか？"), user("u1", "はい", emptyList()), ai("a2", "お箸はおつけしますか？")))
        fake.queuedReads += listOf(waiting, landed)
        model.load()
        advanceUntilIdle()
        assertEquals("a2", model.now.latestTurn?.id)
        assertNull(model.now.outgoing)
        assertEquals(listOf("温めますか？", "お箸はおつけしますか？"), speech.plays.map { it.text })
        model.replay()
        advanceUntilIdle()
        assertEquals(3, speech.plays.size)
    }

    @Test fun `leaving stops the polling`() = runTest {
        fake.state = walkState(listOf(ai("a1", "温めますか？")), pending = TopicChatPending("other", "reply", "はい"))
        val model = model(SceneWalkOpen.Saved("walk-1"))
        model.load()
        advanceTimeBy(3 * POLL + 1)
        val reads = fake.reads
        assertEquals(4, reads)
        model.leave()
        advanceUntilIdle()
        assertEquals(reads, fake.reads)
    }

    // MARK: - 草稿

    @Test fun `what is heard goes after the draft, and typing ends the hold`() = runTest {
        val model = ready()
        model.setDraft("袋は")
        model.beginDictation()
        model.dictated("いりません")
        assertEquals("袋はいりません", model.now.draft)
        model.endDictation()
        model.dictated("late")
        assertEquals("袋はいりません", model.now.draft)
    }

    @Test fun `an answer is held to the server's 300 characters, typed or heard`() = runTest {
        val model = ready()
        model.setDraft("あ".repeat(301))
        assertEquals("あ".repeat(300), model.now.draft)
        model.setDraft("あ".repeat(290))
        model.beginDictation()
        model.dictated("い".repeat(20))
        assertEquals("あ".repeat(290) + "い".repeat(10), model.now.draft)
    }

    @Test fun `refusals map to what the screen says`() {
        assertEquals(Failure.InsufficientPoints, SceneWalkModel.failure(conflict("insufficient_credits")))
        assertEquals(Failure.Busy, SceneWalkModel.failure(conflict("chat_busy")))
        assertEquals(Failure.Outdated, SceneWalkModel.failure(conflict("message_outdated")))
        assertEquals(Failure.Outdated, SceneWalkModel.failure(conflict("request_stale")))
        assertEquals(Failure.Ended, SceneWalkModel.failure(conflict("chat_ended")))
        assertEquals(Failure.AssistLimit, SceneWalkModel.failure(conflict("assist_limit")))
        assertEquals(Failure.SceneUnavailable, SceneWalkModel.failure(ApiError.Http(404, """{"error":"scene_unavailable"}""")))
        assertEquals(Failure.RateLimited, SceneWalkModel.failure(ApiError.Http(429, null)))
        assertEquals(Failure.SignedOut, SceneWalkModel.failure(ApiError.Http(401, null)))
        assertEquals(Failure.Offline, SceneWalkModel.failure(offline()))
        assertNotEquals(Failure.Undelivered, SceneWalkModel.failure(conflict("chat_busy")))
    }
}
