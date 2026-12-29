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
    /** The pass whose missed 問句 this one goes over again. */
    private val retrying: Summary? = null,
    private val report: (Milestone) -> Unit = {},
    private val today: () -> LocalDay = LocalDay::today,
) {
    /** What a pass tells the outside: it began, and it reached the 完成頁. */
    enum class Milestone { Started, Completed }

    sealed interface QuestionPhase {
        data object Presenting : QuestionPhase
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
        /** What was said, to hear again from the summary. */
        val line: SpokenLine? = null,
    ) {
        /** Worth another look on the summary: missed, or got with help. */
        val needsAnotherLook: Boolean get() = wrongTries > 0 || usedHint

        /** A listening 問句 to go over again now. A machine is not one: there is nothing to listen for. */
        val canRetry: Boolean get() = question.kind == SceneQuestion.Kind.Listening && needsAnotherLook
    }

    data class Summary(
        /** Missed or helped first, then the rest, each group in the order asked. */
        val results: List<QuestionResult>,
        /** The scene's standing after this pass. */
        val status: SceneStatus,
        /** How many of `results` are owed a review tomorrow. */
        val dueTomorrow: Int = 0,
        /** Null when there was nothing to practise. */
        val score: SceneScore? = null,
        /** What was understood before this: on the last pass of the same length, or before going over the missed ones. */
        val before: Int? = null,
        /** This is after going over the missed ones. */
        val isRetry: Boolean = false,
    )

    /** The trip this pass takes, on a staged scene. */
    val route: StageRoute? = route ?: ScenePractice.suggestedRoute(scene, store.book.value, today())
    val steps: List<PracticeStep> = if (retrying != null) {
        ScenePractice.steps(scene, retrying.results.filter { it.canRetry }.map { it.question.id }, store.book.value, today())
    } else {
        ScenePractice.plan(scene, store.book.value, today(), this.route)
    }

    private val _phase = MutableStateFlow<Phase>(
        Phase.Finished(Summary(emptyList(), ScenePractice.status(scene, store.book.value, today()))),
    )
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val wrongTries = mutableMapOf<Int, Int>()
    private val hinted = mutableSetOf<Int>()

    /** Steps where the subtitle or slow playback was used: not understood. */
    private val helped = mutableSetOf<Int>()
    private val replies = mutableMapOf<Int, String>()

    /** Props the replies of this pass put on the counter, with the photo they were put in: a bag handed over stays for the 問句 after it. */
    private val placed = linkedSetOf<Pair<String, String>>()

    init {
        // Nothing to practise: the session opens on the done page, which counts as reaching it.
        if (steps.isEmpty()) {
            markFinished()
        } else {
            show(0)
            tell(Milestone.Started)
        }
    }

    val currentStep: PracticeStep? get() = (_phase.value as? Phase.Practising)?.let { steps[it.step] }

    val currentQuestion: SceneQuestion? get() = currentStep?.let { scene.questions[it.questionIndex] }

    /** The 問句 on screen was missed, or got with help. */
    val neededHelp: Boolean
        get() = (_phase.value as? Phase.Practising)?.let { (wrongTries[it.step] ?: 0) > 0 || it.step in hinted } ?: false

    /** 1-based position for the progress line. */
    val position: Pair<Int, Int>? get() = (_phase.value as? Phase.Practising)?.let { it.step + 1 to steps.size }

    fun answer(choiceId: String) {
        val choice = currentQuestion?.choices?.firstOrNull { it.id == choiceId } ?: return
        settle(choiceId, choice.correct)
    }

    /** A reply said on a staged listening 問句. One that does not fit this trip counts as a try. */
    fun reply(reply: StageReply) {
        val phase = _phase.value as? Phase.Practising ?: return
        if (phase.question is QuestionPhase.Revealed) return
        replies[phase.step] = reply.id
        if (reply.fits) scene.stageStep(scene.questions[steps[phase.step].questionIndex].id)?.let { stage ->
            placed += reply.show.orEmpty().map { stage.background to it }
        }
        settle("reply:" + reply.id, reply.fits)
    }

    /**
     * What is on the counter at `stage`: its own props, then what earlier
     * replies left there, as far as the photo has places for them.
     */
    fun props(stage: StageStep): List<String> {
        val own = stage.props.orEmpty()
        val left = placed.filter { it.first == stage.background && it.second !in own }.map { it.second }
        return own + left.take(maxOf(0, scene.media.backdrop(stage.background).spots.size - own.size))
    }

    /** The reply last said on step `step`, so a screen rebuilt mid-pass shows what happened. */
    fun chosenReply(step: Int): String? = replies[step]

    /** A machine run to its end. Only a finish reaches the session, once. */
    fun finish(outcome: MachineOutcome, fits: Boolean) = settle("machine:$outcome", fits)

    /** Slow playback or the subtitle on the 問句 on screen. A review answered with either is not understood. */
    fun noteHint() = note { helped += it }

    /** The meaning of the replies on a review. It says nothing about what the clerk asked, so it is a hint and the review still counts. */
    fun noteMeaning() = note()

    /** Marks the 問句 on screen as hinted, unless it is already answered. */
    private fun note(also: (Int) -> Unit = {}) {
        val phase = _phase.value as? Phase.Practising ?: return
        if (phase.question is QuestionPhase.Revealed) return
        hinted += phase.step
        also(phase.step)
    }

    /**
     * 「請再說一次」: another phrasing of the 問句 on screen. A new one is marked
     * heard. Null when there is nothing else to say.
     */
    fun askAgain(): SpokenLine? {
        val question = currentQuestion ?: return null
        val phrasing = rephrasing() ?: return null
        // Asking again is what one does in the shop: a hint, not a miss.
        note()
        store.update { book ->
            val progress = book.progress(question.id)
            book.copy(questions = book.questions + (question.id to progress.copy(usedPhrasingIds = progress.usedPhrasingIds + phrasing.id)))
        }
        return phrasing.spoken
    }

    /** Whether asking would get an answer. A 問句 with one spoken phrasing besides the review's has none to give. */
    val canAskAgain: Boolean get() = rephrasing() != null

    /**
     * While a review is still ahead, the last unheard phrasing (the hardest,
     * when it is unheard) is kept for it, and asking further repeats one
     * already heard.
     */
    private fun rephrasing(): Phrasing? {
        val step = currentStep ?: return null
        val question = currentQuestion ?: return null
        val heard = store.book.value.progress(question.id).usedPhrasingIds + step.phrasing.id
        val ordered = question.phrasings.filter { it.spoken != null && it.id != step.phrasing.id }.sortedBy { it.isHardest }
        val unheard = ordered.filter { it.id !in heard }
        val spendable = if (reviewAhead(step, question)) unheard.dropLast(1) else unheard
        return spendable.firstOrNull() ?: ordered.firstOrNull { it.id in heard }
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

    fun next() {
        val phase = _phase.value as? Phase.Practising ?: return
        if (phase.question !is QuestionPhase.Revealed) return
        if (phase.step + 1 < steps.size) {
            show(phase.step + 1)
            return
        }
        store.update { it.copy(cursors = it.cursors - scene.id, finishedScenes = it.finishedScenes + scene.id) }
        _phase.value = Phase.Finished(summary())
        tell(Milestone.Completed)
    }

    /** Going over the missed ones is the end of the same pass, not another one. */
    private fun tell(milestone: Milestone) {
        if (retrying == null) report(milestone)
    }

    private fun summary(): Summary {
        val pass = steps.indices.map { index ->
            QuestionResult(
                question = scene.questions[steps[index].questionIndex],
                wrongTries = wrongTries[index] ?: 0,
                usedHint = index in hinted,
                line = steps[index].phrasing.spoken,
            )
        }
        val all = retrying?.results?.map { old -> pass.firstOrNull { it.question.id == old.question.id } ?: old } ?: pass
        val score = SceneScore(all.count { !it.needsAnotherLook }, all.size)
        var before = retrying?.score?.understood
        if (retrying == null) {
            before = store.book.value.lastScores[scene.id]?.takeIf { it.total == score.total }?.understood
            store.update { it.copy(lastScores = it.lastScores + (scene.id to score)) }
        }
        val day = today()
        val tomorrow = QuestionStage.AwaitingReview(day.addingDays(1))
        return Summary(
            results = all.filter { it.needsAnotherLook } + all.filter { !it.needsAnotherLook },
            status = ScenePractice.status(scene, store.book.value, day),
            dueTomorrow = all.count { store.book.value.progress(it.question.id).stage == tomorrow },
            score = score,
            before = before,
            isRetry = retrying != null,
        )
    }

    private fun markFinished() = store.update { it.copy(finishedScenes = it.finishedScenes + scene.id) }

    private fun show(index: Int) {
        _phase.value = Phase.Practising(index, QuestionPhase.Presenting)
        // Leaving halfway through the missed ones is not a pass left halfway.
        if (retrying != null) return
        val question = scene.questions[steps[index].questionIndex].id
        store.update { it.copy(cursors = it.cursors + (scene.id to question)) }
    }

    private fun record(step: PracticeStep, question: SceneQuestion, nextStep: Int) {
        val following = steps.getOrNull(nextStep)?.let { scene.questions[it.questionIndex].id }
        val day = today()
        val understood = understood(nextStep - 1)
        store.update { book ->
            book.copy(
                questions = book.questions + (question.id to ScenePractice.completing(book.progress(question.id), step, understood, day)),
                cursors = if (retrying != null) book.cursors else if (following != null) book.cursors + (scene.id to following) else book.cursors - scene.id,
                lastSceneId = scene.id,
            )
        }
    }
}
