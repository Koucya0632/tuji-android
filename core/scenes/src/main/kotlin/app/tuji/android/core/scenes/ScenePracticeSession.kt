package app.tuji.android.core.scenes

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One pass through a 場面: the planned steps, and where the current 問句 is.
 *
 * A 問句 is presenting → answered wrong (try again, as often as it takes) →
 * revealed → the next one. Progress is written at the reveal, not at "next",
 * so quitting on the reveal does not make the 問句 owed again. The cursor is
 * written as each 問句 is shown, so quitting before the reveal reopens it.
 */
class ScenePracticeSession(
    val scene: PracticeScene,
    private val store: SceneProgressStore,
    route: StageRoute? = null,
    private val today: () -> LocalDay = LocalDay::today,
) {
    sealed interface QuestionPhase {
        data object Presenting : QuestionPhase
        data object Skipped : QuestionPhase
        data class AnsweredWrong(val tried: Set<String>) : QuestionPhase
        data class Revealed(val firstTry: Boolean) : QuestionPhase
    }

    sealed interface Phase {
        data class Practising(val step: Int, val question: QuestionPhase) : Phase
        data class Finished(val summary: Summary) : Phase
    }

    data class QuestionResult(
        val question: SceneQuestion,
        val wrongTries: Int,
        val usedHint: Boolean = false,
        /** A review not understood: it comes back tomorrow. */
        val comesBack: Boolean = false,
    ) {
        /** Worth another look on the summary: missed, or got with help. */
        val needsAnotherLook: Boolean get() = wrongTries > 0 || usedHint
    }

    data class Summary(
        /** Missed or helped first, then the rest, each group in the order asked. */
        val results: List<QuestionResult>,
        val status: SceneStatus,
        val pendingSkipped: Int = 0,
    )

    /** The trip this pass takes, on a staged scene. */
    val route: StageRoute? = route ?: ScenePractice.suggestedRoute(scene, store.book.value, today())
    val steps: List<PracticeStep> = ScenePractice.plan(scene, store.book.value, today(), this.route)

    private val _phase = MutableStateFlow<Phase>(
        Phase.Finished(Summary(emptyList(), ScenePractice.status(scene, store.book.value, today()), store.book.value.skippedQuestions[scene.id].orEmpty().size)),
    )
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val ownerEpoch = store.currentEpoch()
    private val wrongTries = mutableMapOf<Int, Int>()
    private val hinted = mutableSetOf<Int>()
    private val skippedSteps = mutableSetOf<Int>()

    /** Steps where the subtitle or slow playback was used: not understood. */
    private val helped = mutableSetOf<Int>()
    private val replies = mutableMapOf<Int, String>()

    /** Opaque token tied to this session and this particular displayed step. */
    class Attempt internal constructor(internal var contextConfirmed: Boolean) { internal val lease = AttemptLease() }
    private var attempt = Attempt(true)
    private var active = true
    private var skipTransitioning = false
    @Synchronized internal fun invalidate() { active = false; attempt.lease.invalidate() }
    private var machine: SceneMachine? = null
    @get:Synchronized val currentAttempt: Attempt get() = attempt
    @get:Synchronized val currentMachine: SceneMachine? get() = machine

    init {
        check(store.readable.value) { "scene progress is unavailable" }
        // Nothing to practise: the session opens on the done page, which counts as reaching it.
        if (steps.isEmpty()) markFinished() else show(0)
    }

    val currentStep: PracticeStep? get() = (_phase.value as? Phase.Practising)?.let { steps[it.step] }

    val currentQuestion: SceneQuestion? get() = currentStep?.let { scene.questions[it.questionIndex] }

    /** No guidance before an attempt; wrong and revealed phases both retain it. */
    val safetyAfterAttempt: LocalizedText? get() {
        val active = _phase.value as? Phase.Practising ?: return null
        if (active.question is QuestionPhase.Presenting) return null
        return currentQuestion?.safetyAfterAttempt
    }

    @Synchronized fun isSkippedStep(index: Int): Boolean = index in skippedSteps

    /** 1-based position for the progress line. */
    val position: Pair<Int, Int>? get() = (_phase.value as? Phase.Practising)?.let { it.step + 1 to steps.size }

    /** Confirmation belongs to the current attempt and is invalid across account or question changes. */
    @Synchronized fun confirmBeforeQuestion(token: Attempt): Boolean = store.withEpoch(ownerEpoch) {
        if (!active || skipTransitioning || token !== attempt || _phase.value !is Phase.Practising) return@withEpoch false
        token.contextConfirmed = true
        true
    } ?: false

    @Synchronized fun isBeforeQuestionConfirmed(token: Attempt): Boolean = store.withEpoch(ownerEpoch) {
        active && !skipTransitioning && token === attempt && token.contextConfirmed && _phase.value is Phase.Practising
    } ?: false

    @Synchronized
    fun answer(token: Attempt, choiceId: String) {
        store.withEpoch(ownerEpoch) {
            if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch
            val question = currentQuestion ?: return@withEpoch
            val stage = scene.stageStep(question.id)
            if ((question.kind == SceneQuestion.Kind.Listening && stage != null) ||
                (question.kind == SceneQuestion.Kind.Screen && stage?.machine != null)) return@withEpoch
            val choice = question.choices.firstOrNull { it.id == choiceId } ?: return@withEpoch
            settle(choiceId, choice.correct)

        }
    }

    @Synchronized
    fun reply(token: Attempt, replyId: String): Boolean {
        return store.withEpoch(ownerEpoch) {
            if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch false
            val phase = _phase.value as? Phase.Practising ?: return@withEpoch false
            if (phase.question is QuestionPhase.Revealed || phase.question is QuestionPhase.Skipped) return@withEpoch false
            val question = currentQuestion ?: return@withEpoch false
            if (question.kind != SceneQuestion.Kind.Listening) return@withEpoch false
            val reply = scene.stageStep(question.id)?.replies?.firstOrNull { it.id == replyId } ?: return@withEpoch false
            replies[phase.step] = reply.id
            settle("reply:" + reply.id, reply.fits)
            true

            } ?: false
        }

        fun chosenReply(step: Int): String? = replies[step]

        /** The session owns the machine and calculates the result from its own transitions. */
        @Synchronized
        fun machineAction(token: Attempt, action: MachineAction): SceneMachine? {
        return store.withEpoch(ownerEpoch) {
            if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch null
            val phase = _phase.value as? Phase.Practising ?: return@withEpoch null
            if (phase.question is QuestionPhase.Revealed || phase.question is QuestionPhase.Skipped) return@withEpoch null
            val question = currentQuestion ?: return@withEpoch null
            if (question.kind != SceneQuestion.Kind.Screen) return@withEpoch null
            val spec = scene.stageStep(question.id)?.machine ?: return@withEpoch null
            val current = machine ?: return@withEpoch null
            if (current.outcome != null) return@withEpoch null
            val next = current.send(action)
            machine = next
            next.outcome?.let { settle("machine:$it", spec.fits(it)) }
            next

        }
    }

    @Synchronized
    fun resetMachine(token: Attempt): SceneMachine? {
        return store.withEpoch(ownerEpoch) {
            if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch null
            val phase = _phase.value as? Phase.Practising ?: return@withEpoch null
            if (phase.question !is QuestionPhase.AnsweredWrong) return@withEpoch null
            val question = currentQuestion ?: return@withEpoch null
            val spec = scene.stageStep(question.id)?.machine ?: return@withEpoch null
            machine = spec.makeMachine()
            machine

        }
    }


    /** Slow playback or the subtitle on the 問句 on screen. A review answered with either is not understood. */
    @Synchronized
    fun isCurrentAttempt(token: Attempt): Boolean = store.withEpoch(ownerEpoch) {
        active && !skipTransitioning && token === attempt && token.contextConfirmed && (_phase.value as? Phase.Practising)?.question !is QuestionPhase.Skipped && _phase.value is Phase.Practising
    } ?: false

    /** Response playback is available only for this revealed question. */
    @Synchronized
    fun canPlayResponse(token: Attempt): Boolean = store.withEpoch(ownerEpoch) {
        val phase = _phase.value as? Phase.Practising
        active && !skipTransitioning && token === attempt && token.contextConfirmed && phase?.question is QuestionPhase.Revealed
    } ?: false

    /** Related word callbacks belong to the same correctly revealed attempt. */
    @Synchronized
    fun canOpenRelatedWord(token: Attempt, wordId: String): Boolean = store.withEpoch(ownerEpoch) {
        val phase = _phase.value as? Phase.Practising
        active && !skipTransitioning && token === attempt && token.contextConfirmed && phase?.question is QuestionPhase.Revealed &&
            wordId in scene.questions[steps[phase.step].questionIndex].wordIds
    } ?: false

    /** Lease is revoked on a new displayed step, account switch or session end. */
    @Synchronized fun playbackLease(token: Attempt, response: Boolean = false): AttemptLease? = store.withEpoch(ownerEpoch) {
        val phase = _phase.value as? Phase.Practising
        if (active && !skipTransitioning && token === attempt && token.contextConfirmed && phase != null && phase.question !is QuestionPhase.Skipped && (!response || phase.question is QuestionPhase.Revealed)) token.lease else null
    }

    @Synchronized
    fun noteHint(token: Attempt): Boolean = store.withEpoch(ownerEpoch) {
        if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch false
        val phase = _phase.value as? Phase.Practising ?: return@withEpoch false
        if (phase.question is QuestionPhase.Revealed || phase.question is QuestionPhase.Skipped) return@withEpoch false
        note { helped += it }
        true
    } ?: false

    /** Marks the 問句 on screen as hinted, unless it is already answered. */
    private fun note(also: (Int) -> Unit = {}) {
        if (!active) return
        val phase = _phase.value as? Phase.Practising ?: return
        if (phase.question is QuestionPhase.Revealed || phase.question is QuestionPhase.Skipped) return
        hinted += phase.step
        also(phase.step)
    }

    /**
     * 「請再說一次」: another phrasing of the 問句 on screen. A new one is marked
     * heard. While a review is still ahead, the last unheard phrasing (the
     * hardest, when it is unheard) is kept for it, and asking further repeats
     * one already heard. Null when there is nothing else to say.
     */
    @Synchronized
    fun askAgain(token: Attempt): SpokenLine? = store.withEpoch(ownerEpoch) {
        if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch null
        val phase = _phase.value as? Phase.Practising ?: return@withEpoch null
        if (phase.question is QuestionPhase.Revealed || phase.question is QuestionPhase.Skipped) return@withEpoch null
        val step = currentStep ?: return@withEpoch null
        val question = currentQuestion ?: return@withEpoch null
        val heard = store.book.value.progress(question.id).usedPhrasingIds + step.phrasing.id
        val others = question.phrasings.filter { it.spoken != null && it.id != step.phrasing.id }
        val ordered = others.sortedBy { it.isHardest }
        val unheard = ordered.filter { it.id !in heard }
        val spendable = if (reviewAhead(step, question)) unheard.dropLast(1) else unheard
        val phrasing = spendable.firstOrNull() ?: ordered.firstOrNull { it.id in heard } ?: return@withEpoch null
        // Asking again is what one does in the shop: a hint, not a miss.
        note()
        store.withEpoch(ownerEpoch) { store.update { book ->
            val progress = book.progress(question.id)
            book.copy(questions = book.questions + (question.id to progress.copy(usedPhrasingIds = progress.usedPhrasingIds + phrasing.id)))
        } }
        phrasing.spoken
    }

    /** A harder review of `question` comes after this step: it is neither the last review nor a rehearsal of one already reviewed. */
    private fun reviewAhead(step: PracticeStep, question: SceneQuestion): Boolean {
        val progress = store.book.value.progress(question.id)
        if (progress.stage == QuestionStage.Reviewed) return false
        return step.mode != PracticeMode.Review || progress.passes + 1 < ScenePractice.PASSES_NEEDED
    }

    private fun understood(index: Int): Boolean = (wrongTries[index] ?: 0) == 0 && index !in helped

    private fun settle(key: String, correct: Boolean) {
        val phase = _phase.value as? Phase.Practising ?: return
        val question = currentQuestion ?: return
        val tried = when (val q = phase.question) {
            QuestionPhase.Presenting -> emptySet()
            QuestionPhase.Skipped -> return
            is QuestionPhase.AnsweredWrong -> q.tried
            is QuestionPhase.Revealed -> return
        }
        if (!correct) {
            wrongTries[phase.step] = (wrongTries[phase.step] ?: 0) + 1
            _phase.value = Phase.Practising(phase.step, QuestionPhase.AnsweredWrong(tried + key))
            return
        }
        _phase.value = Phase.Practising(phase.step, QuestionPhase.Revealed(firstTry = tried.isEmpty()))
        record(steps[phase.step], question, phase.step + 1)
    }

    /** Skip never reveals or records a correct answer; the safety panel remains until Next. */
    @Synchronized
    fun skip(token: Attempt): Boolean = store.withEpoch(ownerEpoch) {
        if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch false
        val phase = _phase.value as? Phase.Practising ?: return@withEpoch false
        if (phase.question is QuestionPhase.Revealed || phase.question is QuestionPhase.Skipped) return@withEpoch false
        val question = currentQuestion ?: return@withEpoch false
        skipTransitioning = true
        try {
            token.lease.invalidate()
            val recorded = store.withEpoch(ownerEpoch) {
                store.update { book -> book.copy(skippedQuestions = book.skippedQuestions +
                    (scene.id to (book.skippedQuestions[scene.id].orEmpty() + question.id))) }
                active && token === attempt && question.id in store.book.value.skippedQuestions[scene.id].orEmpty()
            } ?: false
            if (!recorded || !active || token !== attempt || store.currentEpoch() != ownerEpoch) return@withEpoch false
            skippedSteps += phase.step
            _phase.value = Phase.Practising(phase.step, QuestionPhase.Skipped)
            true
        } finally {
            skipTransitioning = false
        }
    } ?: false

    @Synchronized
    fun next(token: Attempt) {
        store.withEpoch(ownerEpoch) {
            if (!active || skipTransitioning || token !== attempt || !token.contextConfirmed) return@withEpoch
            val phase = _phase.value as? Phase.Practising ?: return@withEpoch
            if (phase.question !is QuestionPhase.Revealed && phase.question !is QuestionPhase.Skipped) return@withEpoch
            if (phase.step + 1 < steps.size) {
                show(phase.step + 1)
                return@withEpoch
        }
        store.withEpoch(ownerEpoch) { store.update { it.copy(cursors = it.cursors - scene.id, finishedScenes = if (it.skippedQuestions[scene.id].isNullOrEmpty()) it.finishedScenes + scene.id else it.finishedScenes) } }
        val all = steps.indices.filter { it !in skippedSteps }.map { index ->
            QuestionResult(
                question = scene.questions[steps[index].questionIndex],
                wrongTries = wrongTries[index] ?: 0,
                usedHint = index in hinted,
                comesBack = steps[index].mode == PracticeMode.Review && !understood(index),
            )
        }
        _phase.value = Phase.Finished(
            Summary(
                results = all.filter { it.needsAnotherLook } + all.filter { !it.needsAnotherLook },
                status = ScenePractice.status(scene, store.book.value, today()),
                pendingSkipped = store.book.value.skippedQuestions[scene.id].orEmpty().size,
            ),
        )
        attempt.lease.invalidate()
        }
    }


    private fun markFinished() = store.withEpoch(ownerEpoch) { store.update { if (it.skippedQuestions[scene.id].isNullOrEmpty()) it.copy(finishedScenes = it.finishedScenes + scene.id) else it } }

    private fun show(index: Int) {
        attempt.lease.invalidate()
        attempt = Attempt(scene.questions[steps[index].questionIndex].beforeQuestion == null)
        store.registerLease(ownerEpoch, attempt.lease)
        val question = scene.questions[steps[index].questionIndex].id
        machine = scene.stageStep(question)?.machine?.makeMachine()
        _phase.value = Phase.Practising(index, QuestionPhase.Presenting)
        store.withEpoch(ownerEpoch) { store.update { it.copy(cursors = it.cursors + (scene.id to question)) } }
    }

    private fun record(step: PracticeStep, question: SceneQuestion, nextStep: Int) {
        val following = steps.getOrNull(nextStep)?.let { scene.questions[it.questionIndex].id }
        val day = today()
        val understood = understood(nextStep - 1)
        store.withEpoch(ownerEpoch) { store.update { book ->
            book.copy(
                questions = book.questions + (question.id to ScenePractice.completing(book.progress(question.id), step, understood, day)),
                skippedQuestions = book.skippedQuestions.let { existing ->
                    val remaining = existing[scene.id].orEmpty() - question.id
                    if (remaining.isEmpty()) existing - scene.id else existing + (scene.id to remaining)
                },
                cursors = if (following != null) book.cursors + (scene.id to following) else book.cursors - scene.id,
                lastSceneId = scene.id,
            )
        } }
    }
}
