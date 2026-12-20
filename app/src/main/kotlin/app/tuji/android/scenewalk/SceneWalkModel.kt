package app.tuji.android.scenewalk

import app.tuji.android.SceneWalkOpen
import app.tuji.android.assistant.AssistantErrors
import app.tuji.android.core.model.ChatOption
import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.SceneWalkMessage
import app.tuji.android.core.model.SceneWalkState
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.WalkSupport
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.network.ApiError
import app.tuji.android.core.network.SceneWalking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * 場面走一遍 — what the 走一遍 screen holds between the server's answers. iOS's
 * `SceneWalkModel`.
 *
 * Like [app.tuji.android.assistant.TopicChatModel], the server owns the walk
 * and decides every race; this holds only what has not reached it yet: the
 * draft, the answer on its way ([Outgoing]), and what the person leaned on for
 * Moira's current line. Every action ends by drawing the state the server sent
 * back, so nothing here guesses whether an answer landed.
 *
 * Product rules it keeps (docs/SCENE_WALKTHROUGH_DESIGN.md §5 in the parent repo):
 * - Moira's every new line is read out once, in Japanese, and 字幕 starts
 *   closed: a walk practises listening. 重播、慢速、字幕 happen here, free.
 * - An answer carries what was used for the line it answers (字幕 opened,
 *   慢速, 示範回答, 幫我表達, a tapped 回應, 請再說一次). Moira's next line
 *   starts clean.
 * - One answer at a time. A lost, failed or stopped answer goes again under
 *   the same request id, so it is never charged twice.
 * - Out of points mid-walk, the walk stays, to end and read the recap. No 付費頁.
 */
class SceneWalkModel(
    val open: SceneWalkOpen,
    private val repository: SceneWalking,
    private val speaker: WordSpeaking,
    private val uiLanguage: () -> String,
    private val scope: CoroutineScope,
    private val makeRequestId: () -> String = { UUID.randomUUID().toString().lowercase() },
    private val pollIntervalMillis: Long = 2_000,
    private val resolveScene: suspend (SceneId) -> PracticeScene? = { null },
    /** The walk offer's kept balance is behind: `AssistantCaches.sceneWalkOffer.balanceChanged`. */
    private val balanceChanged: () -> Unit = {},
) {
    enum class Failure {
        InsufficientPoints, RateLimited, Busy, Offline, SignedOut, Unavailable, SceneUnavailable, Outdated, AssistLimit, Ended, Failed,

        /**
         * Never from the server: an answer that did not get there and was not
         * stopped by the person — the walk was busy with something else, or a
         * reply being written vanished without a new line. 「這則沒有送到，再送一次？」
         */
        Undelivered,
    }

    sealed interface Phase {
        data object Idle : Phase
        data object Loading : Phase
        data object Ready : Phase
        data class Failed(val failure: Failure) : Phase
    }

    /** The answer on its way, kept until the server's state shows it landed. */
    data class Outgoing(
        val requestId: String,
        val text: String,
        val support: List<WalkSupport>,
        val replyTo: String,
        val status: Status,
        /**
         * Sent before under this request id: a 再送一次, or a reply found
         * being written. It may have landed between the server's two reads
         * and still be refused as outdated, so its text never goes back to
         * the draft — sent again, it would be a second answer, charged again.
         */
        val resent: Boolean = false,
    ) {
        sealed interface Status {
            data object Sending : Status
            /** The person pressed 停止. */
            data object Stopped : Status
            data class Failed(val failure: Failure) : Status
        }

        /** Typed by the person, not a tapped 回應 or 請再說一次: those belong to the line they answered. */
        internal val typed: Boolean get() = WalkSupport.Option !in support && WalkSupport.Again !in support
    }

    /** What is being asked for besides an answer. */
    enum class Work { Starting, Opening, Express, Ending }

    data class Ui(
        val phase: Phase = Phase.Idle,
        val scene: PracticeScene? = null,
        val state: SceneWalkState? = null,
        val outgoing: Outgoing? = null,
        /** What the person leaned on for Moira's current line. */
        val used: Set<WalkSupport> = emptySet(),
        /** Starts closed and closes again on each new line. */
        val subtitlesShown: Boolean = false,
        val exampleShown: Boolean = false,
        val draft: String = "",
        val work: Work? = null,
        /** Why the last 幫我表達, opening, end or 再走一遍 did not happen. */
        val actionFailure: Failure? = null,
        /** An answer came back outdated; nothing goes until the walk as it now is has been read. */
        val rereading: Boolean = false,
    ) {
        /** Moira's newest line: what the person is answering. */
        val latestTurn: SceneWalkMessage? get() = state?.messages?.lastOrNull { it.kind == "ai" && it.ai != null }

        /**
         * Over: the server ended it, or Moira's newest line is her goodbye. No
         * answer goes under a goodbye, even before the server marks the end.
         */
        val isEnded: Boolean get() = state?.let { !it.walk.isActive || latestTurn?.ai?.closing == true } ?: false

        val isWriting: Boolean get() = outgoing?.status == Outgoing.Status.Sending || state?.pending != null

        val canAnswer: Boolean get() = latestTurn != null && !isEnded && !isWriting && work == null && !rereading
        val canSend: Boolean get() = canAnswer && draft.isNotBlank()
        val canExpress: Boolean get() = canAnswer && (state?.assistsLeft ?: 0) > 0
    }

    private val mutable = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = mutable.asStateFlow()
    private val now get() = mutable.value
    private fun update(change: (Ui) -> Ui) {
        mutable.value = change(mutable.value)
    }

    /** An answer and what follows it. */
    private var replyJob: Job? = null
    /** A load, 再走一遍 or opening. */
    private var workJob: Job? = null
    /** The one wait for something the server is still writing. */
    private var pollJob: Job? = null
    private var speakJob: Job? = null
    /** The line [Ui.used] and the two toggles belong to, which was also the last read out. */
    private var lineId: String? = null
    /** 再走一遍's request id until it lands: a lost answer asked again must not start a second walk. */
    private var againRequestId: String? = null
    /** The draft as it was when 語音輸入 began; what is heard goes after it. */
    private var dictationBase: String? = null
    /** The screen is gone: nothing is read out and nothing is waited for. */
    private var left = false
    private var pinnedSceneId: SceneId? = null

    private suspend fun ensureScene(id: SceneId): PracticeScene? {
        if (left) return null
        if (pinnedSceneId != null && pinnedSceneId != id) return null
        val scene = resolveScene(id) ?: return null
        currentCoroutineContext().ensureActive()
        if (!SceneWalkSceneResolver.accepts(scene, id)) return null
        pinnedSceneId = id
        return scene
    }

    private fun rejectScene() {
        speakJob?.cancel(); speakJob = null
        pollJob?.cancel(); pollJob = null
        speaker.stop()
        update { it.copy(phase = Phase.Failed(Failure.SceneUnavailable), state = null, scene = null, outgoing = null) }
    }

    // MARK: - 進入

    /**
     * A 場面's entry carries on the walk it already has (`fresh: false`); only
     * 再走一遍 starts a new one. Undoes [leave]; a model that already has its
     * walk reads it again instead ([refresh]).
     */
    suspend fun load() {
        left = false
        if (now.phase == Phase.Ready) return refresh()
        if (now.phase != Phase.Idle && now.phase !is Phase.Failed) return
        update { it.copy(phase = Phase.Loading) }
        try {
            work(null) {
                try {
                    val state = when (val open = open) {
                        is SceneWalkOpen.Scene -> {
                            val scene = ensureScene(SceneId(open.sceneId)) ?: run { rejectScene(); return@work }
                            update { it.copy(scene = scene) }
                            repository.start(makeRequestId(), uiLanguage(), open.sceneId, scene.revision, open.entry, fresh = false)
                        }
                        is SceneWalkOpen.Saved -> {
                            val read = repository.read(open.walkId, uiLanguage())
                            if (read.walk.id != open.walkId) {
                                rejectScene(); return@work
                            }
                            val scene = ensureScene(SceneId(read.walk.sceneId)) ?: run { rejectScene(); return@work }
                            update { it.copy(scene = scene) }
                            read
                        }
                    }
                    ensureActive()
                    if (!apply(state, switching = true)) return@work
                    update { it.copy(phase = Phase.Ready) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    update { it.copy(phase = Phase.Failed(failure(e))) }
                }
            }
        } finally {
            // Left before the walk came: the next visit loads again.
            if (now.phase == Phase.Loading) update { it.copy(phase = Phase.Idle) }
        }
    }

    /**
     * The screen is in front again: read the walk, and wait again if something
     * is still being written. A wait that ran out would otherwise leave the
     * walk 'writing' for good. Undoes [leave], so a screen that leaves when it
     * goes to the background speaks again when it comes back. Nothing loaded
     * yet (the first load was let go by leaving): it loads.
     */
    suspend fun refresh() {
        left = false
        if (now.state == null) {
            if (now.phase == Phase.Idle || now.phase is Phase.Failed) load()
            return
        }
        reread()
        // Also when the read failed: what is shown is still being written.
        watchPending()
        if (now.state?.pending == null && replyJob?.isActive != true) settleOutgoing(final = true)
    }

    // MARK: - 回答

    fun setDraft(value: String) = update { it.copy(draft = capped(value)) }

    /** A 回應 is sent as it is. */
    fun choose(option: ChatOption) {
        answer(option.answer.text, WalkSupport.Option)
    }

    fun send() {
        val text = now.draft.trim()
        if (text.isEmpty() || !now.canAnswer) return
        dictationBase = null
        update { it.copy(draft = "") }
        answer(text, null)
    }

    /** 「請再說一次」: charged like any answer, never counted as not understanding. */
    fun askAgain() {
        answer(AGAIN_TEXT, WalkSupport.Again)
    }

    private fun answer(text: String, extra: WalkSupport?) {
        val s = now
        val turn = s.latestTurn ?: return
        if (!s.canAnswer) return
        val support = WalkSupport.entries.filter { it in s.used || it == extra }
        update { it.copy(outgoing = Outgoing(makeRequestId(), text, support, turn.id, Outgoing.Status.Sending)) }
        runOutgoing()
    }

    /**
     * 再送一次 — a failed, undelivered or stopped answer, under the same request
     * id with the same text, so the server lands it at most once and charges it
     * at most once.
     *
     * Its support is what it carried plus what this line used since (say,
     * 慢速 before sending again). That is safe: a request that failed or was
     * stopped lands with the resent body's support, and one that already
     * landed ignores the body and is not charged again.
     */
    fun retryOutgoing() {
        val s = now
        val outgoing = s.outgoing ?: return
        if (outgoing.status == Outgoing.Status.Sending || s.isEnded || s.work != null || s.rereading) return
        // Something else is being written; its end says whether this one still stands.
        val pending = s.state?.pending
        if (pending != null && pending.requestId != outgoing.requestId) return
        val support = WalkSupport.entries.filter { it in outgoing.support || it in s.used }
        update { it.copy(outgoing = outgoing.copy(support = support, status = Outgoing.Status.Sending, resent = true)) }
        runOutgoing()
    }

    private fun runOutgoing() {
        val outgoing = now.outgoing ?: return
        val walkId = now.state?.walk?.id ?: return
        replyJob?.cancel()
        replyJob = scope.launch {
            try {
                val state = repository.reply(
                    walkId, outgoing.requestId, uiLanguage(), outgoing.text, outgoing.replyTo, outgoing.support,
                )
                ensureActive()
                apply(state)
                // Still being written (a resend of one that was): the wait's end settles it.
                if (now.state?.pending == null) settleOutgoing(final = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                refused(outgoing, failure(e))
            }
        }
    }

    private suspend fun refused(outgoing: Outgoing, failure: Failure) {
        when (failure) {
            Failure.Outdated, Failure.Ended -> {
                // Moira's line moved on, or the walk ended, before this landed.
                // On its first send nothing under this request id can have
                // landed, so what the person typed goes back to the draft
                // rather than nowhere. A resend may have landed between the
                // server's two reads ([Outgoing.resent]): its text stays out.
                // Nothing goes until the walk as it now is has been read.
                update {
                    it.copy(
                        outgoing = null,
                        rereading = true,
                        draft = if (outgoing.typed && !outgoing.resent && it.draft.isEmpty()) outgoing.text else it.draft,
                    )
                }
                try {
                    reread()
                } finally {
                    update { it.copy(rereading = false) }
                }
            }
            Failure.Busy -> {
                // Something else is being written on this walk. Wait for it; if it
                // was not an answer to this line, this one stays, to go again
                // under its own request id.
                reread()
                if (now.state?.pending == null) settleOutgoing(final = true)
            }
            Failure.InsufficientPoints -> {
                // The walk stays, to end and read the recap. The kept balance is
                // behind: the entry rows must stop offering a walk.
                balanceChanged()
                markOutgoing(outgoing.requestId, Outgoing.Status.Failed(failure))
            }
            else -> markOutgoing(outgoing.requestId, Outgoing.Status.Failed(failure))
        }
    }

    private fun markOutgoing(requestId: String, status: Outgoing.Status) = update { s ->
        val outgoing = s.outgoing?.takeIf { it.requestId == requestId } ?: return@update s
        s.copy(outgoing = outgoing.copy(status = status))
    }

    /**
     * What the server's state says became of the answer: it landed (a newer line
     * exists), it is being written, or — once nothing is left to wait for
     * ([final]) — it did not get there and stays, to go again.
     */
    private fun settleOutgoing(final: Boolean) {
        val s = now
        val outgoing = s.outgoing ?: return
        val latest = s.latestTurn
        if (latest != null && latest.id != outgoing.replyTo) {
            update { it.copy(outgoing = null) }
            return
        }
        val pending = s.state?.pending
        if (pending?.requestId == outgoing.requestId) {
            // A lost answer the server is writing after all. Not one the person stopped.
            if (outgoing.status is Outgoing.Status.Failed) markOutgoing(outgoing.requestId, Outgoing.Status.Sending)
            return
        }
        if (final && pending == null && outgoing.status == Outgoing.Status.Sending) {
            markOutgoing(outgoing.requestId, Outgoing.Status.Failed(Failure.Undelivered))
        }
    }

    /**
     * 停止 — the answer on its way, or a reply found being written after a
     * relaunch. Whichever the server sees first wins: a reply that already
     * landed stays.
     */
    suspend fun stop() {
        val outgoing = now.outgoing ?: return
        val walkId = now.state?.walk?.id ?: return
        if (outgoing.status != Outgoing.Status.Sending) return
        cancelReply()
        markOutgoing(outgoing.requestId, Outgoing.Status.Stopped)
        val stopped = try {
            repository.stop(walkId, outgoing.requestId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The read says what became of it.
            false
        }
        reread()
        // Nothing was there to stop, and the read shows it neither being
        // written nor answered: the reply may not have begun yet. It then
        // begins after the stop, lands and is charged, so look once more a
        // little later rather than leave 「已停止」 standing over it.
        if (!stopped && !left && unsettled(outgoing.requestId)) {
            delay(pollIntervalMillis)
            if (!left) reread()
        }
    }

    /** Still shown as not landed, and not being written either. */
    private fun unsettled(requestId: String): Boolean =
        now.outgoing?.requestId == requestId && now.state?.pending?.requestId != requestId

    private fun cancelReply() {
        replyJob?.cancel()
        replyJob = null
    }

    // MARK: - 語音輸入

    /** What is heard from now on goes after what the draft already holds. */
    fun beginDictation() {
        dictationBase = now.draft.trim()
    }

    /** The whole transcript so far, in place of the last one. Japanese joins without a space. */
    fun dictated(heard: String) {
        val base = dictationBase ?: return
        update { it.copy(draft = capped(base + heard)) }
    }

    /** Typing, or anything else that takes the draft over, ends 語音輸入's hold on it. */
    fun endDictation() {
        dictationBase = null
    }

    // MARK: - 輔助（本機，不扣點）

    /** Moira's line again, at normal speed. Not a support: hearing twice is listening. */
    fun replay() {
        val line = now.latestTurn?.ai?.line ?: return
        say(line.text, 1f)
    }

    fun playSlow() {
        val line = now.latestTurn?.ai?.line ?: return
        update { it.copy(used = it.used + WalkSupport.Slow) }
        say(line.text, SLOW_RATE)
    }

    /** Opening 字幕 counts for the line; closing it again does not take that back. */
    fun toggleSubtitles() = update {
        val shown = !it.subtitlesShown
        it.copy(subtitlesShown = shown, used = if (shown) it.used + WalkSupport.Subtitles else it.used)
    }

    /** 示範回答 — made with the line; no request, no charge. */
    fun showExample() {
        if (now.latestTurn?.ai?.example == null) return
        update { it.copy(exampleShown = true, used = it.used + WalkSupport.Example) }
    }

    /** 幫我表達 — free, two between answers. What comes back fills the draft; it is not sent. */
    suspend fun express(idea: String) {
        val wanted = idea.trim()
        val s = now
        val walkId = s.state?.walk?.id ?: return
        if (wanted.isEmpty() || !s.canExpress) return
        update { it.copy(work = Work.Express, actionFailure = null) }
        try {
            val state = repository.express(walkId, makeRequestId(), uiLanguage(), wanted)
            if (!apply(state)) return
            val express = state.express ?: return
            dictationBase = null
            update { it.copy(draft = express.text, used = it.used + WalkSupport.Express) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            update { it.copy(actionFailure = failure(e)) }
            // An `assist_limit` means the count on screen was behind.
            reread()
        } finally {
            update { it.copy(work = null) }
        }
    }

    // MARK: - 開場、結束、再走一遍

    /** Moira's opening, for a walk whose opening did not arrive. Free. */
    suspend fun retryOpening() {
        val s = now
        val state = s.state ?: return
        if (!state.needsOpening || s.isEnded || s.isWriting || s.work != null) return
        work(Work.Opening) {
            try {
                val opened = repository.opening(state.walk.id, makeRequestId(), uiLanguage())
                ensureActive()
                apply(opened)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                update { it.copy(actionFailure = failure(e)) }
            }
        }
    }

    /**
     * Ends the walk, free. Whatever is still being written will not land, so it
     * is never charged. The state that comes back carries the recap. Works with
     * no points left.
     *
     * A 幫我表達 or an opening still on its way is waited for, so 結束 is never
     * a press that does nothing. An end that fails leaves the answer as it was:
     * one on its way carries on, and 點數不夠了 still says why nothing more goes.
     */
    suspend fun end() {
        val walkId = now.state?.walk?.id ?: return
        if (now.work != null && now.work != Work.Ending) ui.first { it.work == null || it.work == Work.Ending }
        // Another 結束 got there first, or 再走一遍 moved to a new walk meanwhile.
        if (now.work != null || now.state?.walk?.id != walkId) return
        update { it.copy(work = Work.Ending, actionFailure = null) }
        try {
            val ended = repository.end(walkId, makeRequestId(), uiLanguage())
            cancelReply()
            update { it.copy(outgoing = null) }
            apply(ended)
            // As iOS: the entry rows read the balance again after a walk.
            balanceChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            update { it.copy(actionFailure = failure(e)) }
        } finally {
            update { it.copy(work = null) }
        }
    }

    /** The recap's 再走一遍: a new walk on the same 場面, which ends any other. */
    suspend fun walkAgain() {
        val walk = now.state?.walk ?: return
        val sceneId = walk.sceneId
        if (left || now.phase != Phase.Ready || !now.isEnded || now.work != null) return
        work(Work.Starting) {
            try {
                val scene = ensureScene(SceneId(sceneId)) ?: run { rejectScene(); return@work }
                if (now.phase != Phase.Ready || now.state?.walk?.id != walk.id || !now.isEnded) return@work
                update { it.copy(scene = scene) }
                cancelReply()
                pollJob?.cancel()
                dictationBase = null
                update { it.copy(outgoing = null, draft = "") }
                val requestId = againRequestId ?: makeRequestId().also { againRequestId = it }
                val state = repository.start(requestId, uiLanguage(), sceneId, scene.revision, SceneWalkEntry.Again, fresh = true)
                ensureActive()
                // A walk without its opening yet has no line to clear these on.
                update { it.copy(used = emptySet(), subtitlesShown = false, exampleShown = false) }
                if (!apply(state, switching = true)) return@work
                againRequestId = null
                update { it.copy(phase = Phase.Ready) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                update { it.copy(actionFailure = failure(e)) }
            }
        }
    }

    fun clearActionFailure() = update { it.copy(actionFailure = null) }

    /**
     * Leaving the screen: Moira stops talking and says nothing more, and nothing
     * is waited for — a load, 再走一遍 or opening on its way is let go, and so
     * is the answer being written. It lands or not on the server and is there
     * on the way back ([refresh], or a new model's [load]).
     */
    fun leave() {
        left = true
        cancelReply()
        workJob?.cancel()
        workJob = null
        pollJob?.cancel()
        pollJob = null
        speakJob?.cancel()
        speakJob = null
        speaker.stop()
    }

    // MARK: - Bits

    /**
     * Runs [block] as the model's own work, which [leave] can cancel, and waits
     * for it. [kind] is shown while it runs.
     */
    private suspend fun work(kind: Work?, block: suspend CoroutineScope.() -> Unit) {
        workJob?.cancel()
        if (kind != null) update { it.copy(work = kind, actionFailure = null) }
        val job = scope.launch(block = block)
        workJob = job
        try {
            job.join()
        } catch (e: CancellationException) {
            job.cancel()
            throw e
        } finally {
            if (kind != null && now.work == kind) update { it.copy(work = null) }
        }
    }

    /** Reads the walk again. What is on screen stays when that fails; the next action reports. */
    private suspend fun reread() {
        val walkId = now.state?.walk?.id ?: return
        try {
            val state = repository.read(walkId, uiLanguage())
            currentCoroutineContext().ensureActive()
            apply(state)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    /**
     * Draws a state the server sent, unless it is behind the one shown — a read
     * that left before an answer landed and came back after it. Drawing that
     * would move Moira's line back, clear what this line used, and say the old
     * line again. Only a load or 再走一遍 ([switching]) moves to another walk.
     */
    private fun apply(state: SceneWalkState, switching: Boolean = false): Boolean {
        val scene = now.scene
        if (scene == null || pinnedSceneId != SceneId(state.walk.sceneId) ||
            !SceneWalkSceneResolver.accepts(scene, SceneId(state.walk.sceneId)) ||
            SceneWalkOffer.partner(scene) != state.partner) {
            rejectScene()
            return false
        }
        val shown = now.state
        if (shown != null) {
            if (shown.walk.id != state.walk.id && !switching) return false
            if (shown.walk.id == state.walk.id && isBehind(state, shown)) return false
        }
        update { it.copy(state = state) }
        syncLine()
        adoptPending()
        settleOutgoing(final = false)
        watchPending()
        return true
    }

    /**
     * A reply the server is writing that this model did not send — the app was
     * closed mid-answer, or the screen was left and opened again. It becomes
     * the answer on its way: it shows as waiting, 停止 reaches it by its request
     * id, and if it does not land it goes again as itself ([Outgoing.resent]).
     *
     * What it leaned on was not kept, so a resend carries what is used from now
     * on, plus what its words show: 請再說一次's sentence is `again` (never an
     * answer to the 問句), and one of the line's 回應 is `option`.
     */
    private fun adoptPending() {
        val s = now
        if (s.outgoing != null) return
        val pending = s.state?.pending ?: return
        val text = pending.text
        val turn = s.latestTurn
        if (pending.kind != "reply" || text == null || turn == null) return
        val tapped = turn.ai?.options?.any { it.answer.text == text } == true
        val support = WalkSupport.entries.filter {
            (it == WalkSupport.Again && text == AGAIN_TEXT) || (it == WalkSupport.Option && tapped)
        }
        update { it.copy(outgoing = Outgoing(pending.requestId, text, support, turn.id, Outgoing.Status.Sending, resent = true)) }
    }

    /**
     * Something is being written: ask until it lands or the server gives up on
     * it. The server lets a pending request go after 150 s, so the wait lasts
     * longer than that and always ends with the request settled.
     */
    private fun watchPending() {
        if (left || now.state?.pending == null || pollJob?.isActive == true) return
        pollJob = scope.launch {
            var waited = 0L
            while (now.state?.pending != null && waited < POLL_LIMIT_MILLIS) {
                delay(pollIntervalMillis)
                waited += pollIntervalMillis
                reread()
            }
            // An answer whose own call is still out settles when that call comes back.
            if (replyJob?.isActive != true) settleOutgoing(final = true)
        }
    }

    /**
     * A new line from Moira: what was used for the last one is let go, 字幕 and
     * 示範 close, and she says it — once, however often the walk is read.
     *
     * One that answers the person's line means a reply was charged, however
     * it reached this screen: its own response, a poll after a relaunch or a
     * lost response, a stop that lost to it, or another device. The entry rows
     * then read the balance again, so they stop offering a walk it no longer
     * covers.
     */
    private fun syncLine() {
        val latest = now.latestTurn ?: return
        val line = latest.ai ?: return
        if (latest.id == lineId) return
        val opened = lineId == null
        lineId = latest.id
        update { it.copy(used = emptySet(), subtitlesShown = false, exampleShown = false) }
        if (!opened && answersTheLearner(latest)) balanceChanged()
        // A walk opened already over shows its recap; she does not say goodbye again.
        if (opened && now.isEnded) return
        say(line.line.text, 1f)
    }

    /** Whether [line] comes straight after one of the person's answers (an opening does not). */
    private fun answersTheLearner(line: SceneWalkMessage): Boolean {
        val messages = now.state?.messages ?: return false
        val at = messages.indexOfLast { it.id == line.id }
        return messages.getOrNull(at - 1)?.kind == "user"
    }

    private fun say(text: String, rate: Float) {
        if (left) return
        speakJob?.cancel()
        speakJob = scope.launch {
            try {
                speaker.speak(text, TargetLanguage.JA, JAPANESE_ACCENT, rate)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // No voice is no reason to stop the walk; 字幕 is there.
            }
        }
    }

    /**
     * Whether [incoming], the same walk as [shown], is older: it reopens a walk
     * shown as ended, or lacks a line the screen already has. A line the screen
     * has not seen makes it newer.
     */
    private fun isBehind(incoming: SceneWalkState, shown: SceneWalkState): Boolean {
        if (!shown.walk.isActive && incoming.walk.isActive) return true
        val last = incoming.messages.lastOrNull()?.id ?: return shown.messages.isNotEmpty()
        val at = shown.messages.indexOfLast { it.id == last }
        return at in 0 until shown.messages.lastIndex
    }

    internal companion object {
        /** 「請再說一次」, word for word the server's `WALK_AGAIN_TEXT`. */
        const val AGAIN_TEXT = "すみません、もう一度お願いします"

        /** 慢速, against normal speed. */
        const val SLOW_RATE = 0.6f

        /** The Japanese voice, as 場面練習 asks for it. */
        const val JAPANESE_ACCENT = "jp"

        /** Longer than the server's 150 s pending expiry (tuji-web `PENDING_EXPIRY_SECONDS`). */
        const val POLL_LIMIT_MILLIS = 180_000L

        /** The server's cap on an answer (tuji-web `walkReplyInput.text`); a longer one is refused every time. */
        const val MAX_ANSWER_LENGTH = 300

        /** [text] cut to [MAX_ANSWER_LENGTH], never between the two halves of an emoji. */
        fun capped(text: String): String {
            if (text.length <= MAX_ANSWER_LENGTH) return text
            val end = if (Character.isHighSurrogate(text[MAX_ANSWER_LENGTH - 1])) MAX_ANSWER_LENGTH - 1 else MAX_ANSWER_LENGTH
            return text.substring(0, end)
        }

        fun failure(error: Throwable): Failure = when {
            error is ApiError.Transport -> Failure.Offline
            AssistantErrors.status(error) == 409 -> when (AssistantErrors.reason(error)) {
                "insufficient_credits" -> Failure.InsufficientPoints
                "chat_busy" -> Failure.Busy
                "message_outdated", "request_stale" -> Failure.Outdated
                "assist_limit" -> Failure.AssistLimit
                "chat_ended" -> Failure.Ended
                else -> Failure.Failed
            }
            // The server will not walk this 場面 for this account; any other 404
            // is a walk that is gone or the feature switched off.
            AssistantErrors.status(error) == 404 ->
                if (AssistantErrors.reason(error) == "scene_unavailable") Failure.SceneUnavailable else Failure.Unavailable
            AssistantErrors.status(error) == 429 -> Failure.RateLimited
            AssistantErrors.status(error) == 401 -> Failure.SignedOut
            // Not enrolled in 罐頭點數, or a write the server would not take from here.
            AssistantErrors.status(error) == 403 -> Failure.Unavailable
            else -> Failure.Failed
        }
    }
}
