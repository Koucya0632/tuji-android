package app.tuji.android.scenes

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.GlossToken
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.MachineAction
import app.tuji.android.core.scenes.MachineControl
import app.tuji.android.core.scenes.MachineControl.HardwareKind
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.PracticeMode
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneMachine
import app.tuji.android.core.scenes.ScenePracticeSession
import app.tuji.android.core.scenes.ScenePracticeSession.Phase
import app.tuji.android.core.scenes.ScenePracticeSession.QuestionPhase
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.ScreenMock
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.core.scenes.StageCard
import app.tuji.android.core.scenes.StageMoment
import app.tuji.android.core.scenes.StageReply
import app.tuji.android.core.scenes.StageStep
import app.tuji.android.core.scenes.yen
import kotlinx.coroutines.delay

// A visit to a staged 場面, from the door to the goodbye, on one screen
// (tuji-ios `StagedPracticeView`): the photo and Moira stay, and each 問句
// changes only what lies on the counter and what the box says. A listening
// 問句 is answered by picking what to say back; a screen 問句 by working the
// machine.

/** One 問句 of the visit and what has happened at it. The next one starts afresh. */
@Stable
private class Turn(private val scenes: Scenes, val session: ScenePracticeSession, val index: Int, val stage: StageStep, phase: QuestionPhase, heardBefore: String? = null) {
    val step = session.steps[index]
    val question = session.scene.questions[step.questionIndex]

    /** The line last played. Another phrasing takes the first one's place. */
    var line by mutableStateOf(question.phrasings.firstNotNullOfOrNull { phrasing -> phrasing.spoken?.takeIf { it.audio == heardBefore } })
        private set

    /** The playback that is on. Null once it has been heard to its end. */
    var saying by mutableStateOf<Any?>(null)
        private set

    /** The playback the traveller's turn waits for. */
    private var hearing: Any? = null

    /** It has been heard to its end. Before that, the replies would say what it is about. */
    var heard by mutableStateOf(phase !is QuestionPhase.Presenting)
        private set
    var subtitles by mutableStateOf(false)
        private set
    var showsMeaning by mutableStateOf(false)
        private set
    var chosen by mutableStateOf(session.chosenReply(index)?.let { id -> stage.replies?.firstOrNull { it.id == id } })
        private set
    var machine by mutableStateOf<SceneMachine?>(stage.machine?.makeMachine())
        private set

    /** What followed the answer has been on show long enough. */
    var settled by mutableStateOf(phase is QuestionPhase.Revealed)

    val isWaiting: Boolean get() = !heard && step.phrasing.spoken != null

    fun play(spoken: SpokenLine, rate: Float = 1f) = play(spoken, rate, Any())

    /** Play `spoken` with nothing to answer by until it ends. */
    fun listen(spoken: SpokenLine) {
        val playback = Any()
        heard = false
        hearing = playback
        play(spoken, 1f, playback)
    }

    private fun play(spoken: SpokenLine, rate: Float, playback: Any) {
        line = spoken
        saying = playback
        scenes.play(spoken, session.scene, rate) { ended(playback) }
    }

    fun ended(playback: Any) {
        if (hearing === playback) heard = true
        if (saying === playback) saying = null
    }

    /** Null while the session is somewhere else. */
    private val phase: QuestionPhase? get() = (session.phase.value as? Phase.Practising)?.takeIf { it.step == index }?.question

    fun choose(reply: StageReply) {
        val before = phase
        // A slip on its way out can still be under a finger.
        if (isWaiting || before == null || before is QuestionPhase.Revealed) return
        chosen = reply
        session.reply(reply)
        val spoken = step.phrasing.spoken
        when {
            reply.fits -> if (reply.isSpoken) scenes.say(reply, session.scene)
            spoken == null -> Unit
            // Hear it again. The first time with nothing else to go by.
            before is QuestionPhase.Presenting -> listen(spoken)
            else -> play(spoken)
        }
    }

    fun send(action: MachineAction) {
        val spec = stage.machine ?: return
        val next = machine?.send(action) ?: return
        machine = next
        next.outcome?.let { session.finish(it, spec.fits(it)) }
    }

    fun startOver() {
        machine = stage.machine?.makeMachine()
    }

    fun slower() {
        session.noteHint()
        line?.let { play(it, 0.8f) }
    }

    fun askAgain() {
        session.askAgain()?.let { play(it) }
    }

    fun toggleSubtitles() {
        subtitles = !subtitles
        if (subtitles) session.noteHint()
    }

    fun showMeaning() {
        showsMeaning = true
        session.noteMeaning()
    }

    companion object {
        /** A word opens as a page of its own. On the way back the session knows everything but which line was heard last. */
        fun saver(make: (String?) -> Turn) = Saver<Turn, String>(save = { it.line?.audio }, restore = make)
    }
}

/** A 問句 as it stands on screen. */
private class Ask(val turn: Turn, val phase: QuestionPhase, val moment: StageMoment, val intent: String, val language: UiLanguage) {
    val step get() = turn.step
    val question get() = turn.question
    val stage get() = turn.stage
    val spoken: SpokenLine? get() = step.phrasing.spoken
    val tried: Set<String> get() = (phase as? QuestionPhase.AnsweredWrong)?.tried.orEmpty()

    /** What to know here beyond the intent. A screen with one key to press says which; a machine is worked by the intent. */
    val note: LocalizedText? get() = if (question.kind == SceneQuestion.Kind.Screen && stage.machine == null) question.goal else stage.note

    /** The machine was run to its end, and not the way the trip wanted. */
    val isRunOut: Boolean get() = turn.machine?.outcome != null && phase !is QuestionPhase.Revealed

    /** The parts of the machine the traveller uses with their hands. */
    val hardware: List<MachineControl> get() = turn.machine?.screen?.hardware.orEmpty()

    /** Where the machine put what it has let out. */
    val tray: HardwareKind? get() = hardware.firstNotNullOfOrNull { control ->
        (control.role as? MachineControl.Role.Hardware)?.kind?.takeIf { it is HardwareKind.Tray || it == HardwareKind.TicketTray }
    }
}

/** What lies on the counter, with everything that is drawn of it: the last thing keeps its looks while it fades. */
private sealed interface OnCounter {
    data object Nothing : OnCounter
    data class Card(val index: Int, val card: StageCard) : OnCounter
    data class Slips(
        val index: Int,
        val replies: List<StageReply>,
        val missed: Set<String>,
        val told: StageReply?,
        val given: StageReply?,
        val showsMeaning: Boolean,
        val canAskMeaning: Boolean,
    ) : OnCounter
    data class Machine(val index: Int, val machine: SceneMachine, val brand: String?) : OnCounter
    data class Screen(val index: Int, val screen: ScreenMock, val tried: Set<String>, val correctId: String?) : OnCounter
    data class Paper(val turn: Turn, val line: SpokenLine?, val said: StageReply?, val opensAtOnce: Boolean) : OnCounter
    data class Done(val summary: ScenePracticeSession.Summary) : OnCounter

    /** The same for as long as it is the same thing lying there. */
    val key: Any get() = when (this) {
        Nothing -> "nothing"
        is Card -> "card" to index
        is Slips -> "slips" to index
        is Machine -> "machine" to index
        is Screen -> "screen" to index
        is Paper -> "paper" to turn.index
        is Done -> "done"
    }
}

@Composable
internal fun StagedPractice(
    scenes: Scenes,
    session: ScenePracticeSession,
    phase: Phase,
    language: UiLanguage,
    isMember: Boolean,
    relatedWords: (List<String>) -> List<SceneWord>,
    onOpenWord: (String) -> Unit,
    /** Go over the missed 問句 again. */
    onRetry: (ScenePracticeSession.Summary) -> Unit,
    onClose: () -> Unit,
    onUnlock: () -> Unit,
    walkRow: @Composable (PracticeScene, Modifier) -> Unit,
) {
    val scene = session.scene
    val route = session.route
    val intent = route?.intent?.resolved(language).orEmpty()
    // Nothing plays until the traveller walks in. Coming back from a word page they already have.
    var entered by remember {
        mutableStateOf(route == null || (phase is Phase.Practising && (phase.step > 0 || phase.question !is QuestionPhase.Presenting)))
    }
    var glossed by remember { mutableStateOf<GlossToken?>(null) }
    val turn = (phase as? Phase.Practising)?.let { now -> rememberTurn(scenes, session, now) }
    val ask = turn?.let {
        val at = phase.question
        Ask(it, at, StageMoment.of(entered, at, it.question.kind, it.isWaiting, it.settled), intent, language)
    }
    val moment = ask?.moment
    val summary = (phase as? Phase.Finished)?.summary

    turn?.let { FirstLine(it, entered) }
    ReadyPhotos(scenes, remember(session) { session.places() }, scene.media)
    val isRead = isReadOut()
    LaunchedEffect(turn, moment == StageMoment.Happening) {
        if (moment != StageMoment.Happening) return@LaunchedEffect
        // Nothing on this screen may be passed over by someone who hears it read out.
        if (!isRead) delay(2_000)
        turn.settled = true
    }

    StageScreen(
        scenes = scenes,
        place = if (ask != null) place(ask) else goodbye(session),
        language = language,
        intent = intent,
        tab = if (ask != null) tab(ask) else scene.host?.let { speakerLabel(it, language) } ?: speakerLabel(Phrasing.Speaker.Clerk),
        count = session.position?.takeIf { moment != StageMoment.Door }?.let { (at, of) -> "$at / $of" },
        closeLabel = stringResource(if (turn?.step?.mode == PracticeMode.Review) R.string.scene_end_review else R.string.scene_end_practice),
        onClose = onClose,
        onCounter = if (ask != null) onCounter(ask) else summary?.let { OnCounter.Done(it) } ?: OnCounter.Nothing,
        kind = OnCounter::key,
        counter = { shown ->
            when (shown) {
                OnCounter.Nothing -> Unit
                is OnCounter.Card -> StageCardView(shown.card, Modifier.padding(bottom = 28.dp))
                is OnCounter.Slips -> StageSlips(
                    shown.replies, language, shown.missed, shown.told, shown.given, shown.showsMeaning,
                    askMeaning = { turn?.showMeaning(); Unit }.takeIf { shown.canAskMeaning },
                    choose = { turn?.choose(it) },
                )
                is OnCounter.Machine -> KeysInSight { MachineView(shown.machine, shown.brand) { turn?.send(it) } }
                is OnCounter.Screen -> KeysInSight { ScreenMockView(shown.screen, shown.tried, shown.correctId) { session.answer(it) } }
                is OnCounter.Paper -> StageAnswerPaper(
                    scenes = scenes,
                    scene = scene,
                    question = shown.turn.question,
                    speaker = speakerLabel(shown.turn.step.phrasing, language),
                    line = shown.line,
                    said = shown.said,
                    words = relatedWords(shown.turn.question.wordIds),
                    opensAtOnce = shown.opensAtOnce,
                    language = language,
                    onOpenWord = onOpenWord,
                    onPick = { glossed = it },
                )
                is OnCounter.Done -> SceneDonePaper(scenes, scene, shown.summary, language, isMember, onUnlock, walkRow)
            }
        },
        moment = turn to moment,
        // No need to sit through what happened.
        modifier = if (moment == StageMoment.Happening) Modifier.pointerInput(turn) { detectTapGestures { turn.settled = true } } else Modifier,
    ) {
        when {
            ask != null -> AskWords(ask, onEnter = { entered = true })
            summary != null -> SceneDoneWords(scene, summary, onRetry = { onRetry(summary) }, onDone = onClose)
        }
    }
    GlossSheet(glossed, language) { glossed = null }
}

@Composable
private fun rememberTurn(scenes: Scenes, session: ScenePracticeSession, now: Phase.Practising): Turn {
    fun make(heardBefore: String?) =
        Turn(scenes, session, now.step, checkNotNull(session.scene.stageStep(session.scene.questions[session.steps[now.step].questionIndex].id)), now.question, heardBefore)
    return rememberSaveable(session, now.step, saver = Turn.saver(::make)) { make(null) }
}

/** The clerk speaks first: on walking in, then once for each 問句. */
@Composable
private fun FirstLine(turn: Turn, entered: Boolean) {
    LaunchedEffect(turn, entered) {
        val spoken = turn.step.phrasing.spoken
        if (!entered || turn.heard || turn.line != null || spoken == null) return@LaunchedEffect
        delay(if (turn.index == 0) 900 else 500)
        turn.listen(spoken)
    }
    // A phone call or another app can end a clip without a word about it. The longest one is under 6 seconds.
    LaunchedEffect(turn.saying) {
        val playback = turn.saying ?: return@LaunchedEffect
        delay(10_000)
        turn.ended(playback)
    }
}

@Composable
private fun isReadOut(): Boolean {
    val context = LocalContext.current
    return remember(context) { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
}

// MARK: - The place

private fun place(ask: Ask): StagePlace {
    val turn = ask.turn
    val isScreen = ask.question.kind == SceneQuestion.Kind.Screen
    val props = turn.session.props(ask.stage)
    // What lies on the counter for the traveller takes the props' place. A machine stands among them.
    val showsProps = when (ask.moment) {
        StageMoment.Door, is StageMoment.Listening, StageMoment.Happening -> true
        StageMoment.Acting -> isScreen
        StageMoment.Told, StageMoment.Paper -> false
    }
    return StagePlace(
        name = ask.stage.background,
        media = turn.session.scene.media,
        pose = when (val moment = ask.moment) {
            StageMoment.Door -> ClerkPose.Greet
            is StageMoment.Listening -> if (moment.again) ClerkPose.Confused else ClerkPose.Listen
            StageMoment.Acting -> when {
                ask.stage.machine != null -> if (ask.isRunOut) ClerkPose.Confused else if (ask.tray == null) ClerkPose.Point else ClerkPose.Nod
                ask.tried.isNotEmpty() -> ClerkPose.Confused
                isScreen -> ClerkPose.Point
                else -> ClerkPose.Listen
            }
            StageMoment.Told -> ClerkPose.Confused
            StageMoment.Happening, StageMoment.Paper -> ClerkPose.Nod
        },
        props = props,
        away = if (!showsProps) props.toSet() else if (ask.moment == StageMoment.Happening) turn.chosen?.hide.orEmpty().toSet() else emptySet(),
    )
}

/** The photo of each 問句, in the order of the visit. */
private fun ScenePracticeSession.places(): List<String> = steps.mapNotNull { scene.stageStep(scene.questions[it.questionIndex].id)?.background }

/** Where the visit ended. */
private fun goodbye(session: ScenePracticeSession): StagePlace? =
    (session.places().lastOrNull() ?: session.scene.stage?.doorPhoto)?.let { StagePlace(it, session.scene.media, ClerkPose.Goodbye) }

// MARK: - On the counter

private fun onCounter(ask: Ask): OnCounter {
    val turn = ask.turn
    return when (ask.moment) {
        StageMoment.Door -> OnCounter.Nothing
        is StageMoment.Listening -> ask.stage.card?.let { OnCounter.Card(turn.index, it) } ?: OnCounter.Nothing
        StageMoment.Acting, StageMoment.Told, StageMoment.Happening -> if (ask.question.kind == SceneQuestion.Kind.Listening) slips(ask) else screen(ask)
        StageMoment.Paper -> {
            val said = turn.chosen?.takeIf { it.isSpoken }
            OnCounter.Paper(turn, turn.line ?: ask.spoken, said, opensAtOnce = turn.session.neededHelp || said == null)
        }
    }
}

/** In large type a machine can be taller than its room. Its keys are at its foot, so it scrolls from there. */
@Composable
private fun KeysInSight(machine: @Composable () -> Unit) {
    Box(Modifier.verticalScroll(rememberScrollState(), reverseScrolling = true)) { machine() }
}

private fun slips(ask: Ask): OnCounter {
    val turn = ask.turn
    val replies = ask.stage.replies(ask.step.phrasing.id)
    val isDone = ask.moment == StageMoment.Happening
    val hidesMeaning = ask.step.mode == PracticeMode.Review && !turn.showsMeaning && !isDone
    return OnCounter.Slips(
        index = turn.index,
        replies = replies,
        missed = replies.map { it.id }.filterTo(mutableSetOf()) { "reply:$it" in ask.tried },
        told = turn.chosen?.takeIf { ask.moment == StageMoment.Told },
        given = turn.chosen?.takeIf { isDone },
        showsMeaning = !hidesMeaning,
        canAskMeaning = hidesMeaning && replies.any { it.isSpoken },
    )
}

private fun screen(ask: Ask): OnCounter {
    val turn = ask.turn
    turn.machine?.let { return OnCounter.Machine(turn.index, it, ask.stage.machine?.brand) }
    val screen = ask.step.phrasing.screen ?: return OnCounter.Nothing
    return OnCounter.Screen(turn.index, screen, ask.tried, ask.question.correctChoice?.id?.takeIf { ask.phase is QuestionPhase.Revealed })
}

// MARK: - In the box

/** Whose words the box shows. None when it only says what happened. */
@Composable
private fun tab(ask: Ask): String? {
    val speaker = speakerLabel(ask.step.phrasing, ask.language)
    return when (ask.moment) {
        StageMoment.Door -> stringResource(R.string.scene_you_want)
        is StageMoment.Listening, StageMoment.Told -> speaker
        StageMoment.Acting -> speaker.takeUnless { ask.isRunOut || ask.tray != null }
        StageMoment.Happening, StageMoment.Paper -> speaker.takeIf { ask.turn.chosen?.answer != null }
    }
}

@Composable
private fun ColumnScope.AskWords(ask: Ask, onEnter: () -> Unit) = when (val moment = ask.moment) {
    StageMoment.Door -> {
        Spacer(Modifier.weight(1f))
        StageNews(ask.intent, Modifier.padding(top = TujiSpace.S2, bottom = TujiSpace.S3), leading = 28)
        Spacer(Modifier.weight(1f))
        StageGo(ask.turn.session.route?.enter?.resolved(ask.language).orEmpty(), onEnter)
    }
    is StageMoment.Listening -> Listening(ask, moment.again)
    StageMoment.Acting -> if (ask.isRunOut) StartOver(ask) else Acting(ask)
    StageMoment.Told -> Told(ask)
    StageMoment.Happening -> Outcome(ask) { Premise(ask) }
    StageMoment.Paper -> Outcome(ask) {
        val session = ask.turn.session
        val isLast = session.position?.let { (at, of) -> at == of } ?: true
        Spacer(Modifier.weight(1f))
        StageGo(stringResource(if (isLast) R.string.scene_see_result else R.string.scene_next), { session.next() })
    }
}

@Composable
private fun Premise(ask: Ask, modifier: Modifier = Modifier) {
    val covers = ask.moment == StageMoment.Acting || ask.moment == StageMoment.Told
    StagePremise(
        ask.intent,
        modifier,
        // With nothing said, the first row has it.
        now = ask.note?.resolved(ask.language).takeIf { ask.spoken != null },
        // It lies on the counter itself until something covers it.
        slip = ask.stage.card?.takeIf { covers }?.let { SlipWords(it.title, it.lines) },
    )
}

/** Buttons where it was, so the box keeps its height while a machine is worked, unless that would push them out of sight. */
@Composable
private fun InPlaceOfPremise(ask: Ask, buttons: @Composable () -> Unit) {
    val isCrowded = LocalStageIsCrowded.current
    Box(Modifier.fillMaxWidth().padding(top = if (isCrowded) TujiSpace.S3 else 0.dp), contentAlignment = Alignment.BottomStart) {
        if (!isCrowded) Premise(ask, Modifier.alpha(0f).clearAndSetSemantics {})
        buttons()
    }
}

@Composable
private fun ColumnScope.Listening(ask: Ask, again: Boolean) = StageRows(
    saying = { StageBars(isLoud = ask.turn.saying != null) },
    doing = {
        Text(
            stringResource(
                when {
                    again -> R.string.scene_listen_again_note
                    ask.question.kind == SceneQuestion.Kind.Screen -> R.string.scene_listen_then_tap
                    else -> R.string.scene_listen_then_answer
                },
            ),
            style = (if (again) TujiType.bodySmStrong else TujiType.bodySm).leading(20),
            color = if (again) TujiColor.Paper else TujiColor.Paper3,
        )
    },
) { Premise(ask) }

@Composable
private fun ColumnScope.Acting(ask: Ask) {
    val turn = ask.turn
    val tray = ask.tray
    val hardware = ask.hardware
    StageRows(
        saying = {
            when {
                tray != null -> StageNews(stringResource(issued(tray)))
                ask.spoken == null -> StageNews((ask.note ?: ask.question.goal).resolved(ask.language))
                turn.subtitles -> turn.line?.let { StageLine(it.text) }
                else -> StageBars(isLoud = turn.saying != null)
            }
        },
        doing = { if (ask.spoken != null && tray == null) Tools(turn) },
    ) {
        if (hardware.isEmpty()) Premise(ask) else InPlaceOfPremise(ask) { Hardware(hardware, turn::send) }
    }
}

@Composable
private fun ColumnScope.Told(ask: Ask) = StageRows(
    saying = { ask.turn.line?.let { StageLine(it.text) } },
    doing = {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Replay(ask.turn)
            Text(
                ask.question.meaning(ask.turn.line)?.resolved(ask.language).orEmpty(),
                style = TujiType.bodyStrong.leading(22),
                color = TujiColor.Paper,
                modifier = Modifier.weight(1f),
            )
            Slower(ask.turn)
        }
    },
) { Premise(ask) }

/** What the clerk says back and what happens, then `rest`. */
@Composable
private fun ColumnScope.Outcome(ask: Ask, rest: @Composable ColumnScope.() -> Unit) {
    val happened = happened(ask)
    val answer = ask.turn.chosen?.answer
    StageRows(
        saying = { if (answer != null) StageSaid(answer.text, answer.meaning.resolved(ask.language)) else StageNews(happened) },
        doing = { if (answer != null) Text(happened, style = TujiType.bodySmStrong.leading(20), color = TujiColor.Paper) },
        why = rest,
    )
}

@Composable
private fun happened(ask: Ask): String {
    ask.turn.chosen?.let { return it.result.resolved(ask.language) }
    val key = ask.question.correctChoice?.takeIf { ask.stage.machine == null }?.let { ask.step.phrasing.screen?.label(it.id) }
    return if (key != null) stringResource(R.string.scene_press, key) else stringResource(R.string.scene_correct)
}

// MARK: Hearing it again

@Composable
private fun Replay(turn: Turn) = StageReplay { turn.step.phrasing.spoken?.let { turn.play(it) } }

@Composable
private fun Slower(turn: Turn, air: Dp = 8.dp, hasIcon: Boolean = true) = StageTool(
    stringResource(R.string.scene_slow),
    turn::slower,
    air = air,
    glyph = icon(hasIcon) { size, color -> TujiGlyph.Tortoise(size = size, tint = color) },
)

@Composable
private fun Tools(turn: Turn) = FirstThatFits(
    Orientation.Horizontal,
    { ToolRow(turn, Modifier.fillMaxWidth()) },
    { ToolRow(turn, Modifier.fillMaxWidth(), air = 4.dp) },
    { ToolRow(turn, Modifier.fillMaxWidth(), air = 4.dp, hasIcons = false) },
    { ToolRow(turn, Modifier.horizontalScroll(rememberScrollState())) },
)

@Composable
private fun ToolRow(turn: Turn, modifier: Modifier, air: Dp = 8.dp, hasIcons: Boolean = true) {
    val apart = Modifier.padding(start = TujiSpace.S1)
    Row(modifier, horizontalArrangement = Arrangement.SpaceBetween) {
        Replay(turn)
        if (turn.session.canAskAgain) Box(apart) {
            StageTool(
                stringResource(R.string.scene_say_again),
                turn::askAgain,
                air = air,
                glyph = icon(hasIcons) { size, color -> TujiGlyph.SpeechBubble(size = size, tint = color) },
            )
        }
        Box(apart) { Slower(turn, air, hasIcons) }
        Box(apart) {
            StageTool(
                stringResource(R.string.scene_subtitles),
                turn::toggleSubtitles,
                isOn = turn.subtitles,
                air = air,
                glyph = icon(hasIcons) { size, color -> TujiGlyph.Captions(size = size, tint = color) },
            )
        }
    }
}

private fun icon(isShown: Boolean, glyph: @Composable (Dp, Color) -> Unit) = glyph.takeIf { isShown }

// MARK: At a machine

@Composable
private fun ColumnScope.StartOver(ask: Ask) = StageRows(
    saying = { StageNews(ask.question.goal.resolved(ask.language)) },
    doing = { Text(stringResource(R.string.scene_try_again), style = TujiType.bodySm.leading(20), color = TujiColor.Paper3) },
) {
    InPlaceOfPremise(ask) { StageGo(stringResource(R.string.scene_restart), ask.turn::startOver) }
}

private fun issued(tray: HardwareKind): Int = when {
    tray == HardwareKind.TicketTray -> R.string.scene_paid_ticket
    tray is HardwareKind.Tray && tray.withChange -> R.string.scene_paid_change_receipt
    else -> R.string.scene_paid_receipt
}

@Composable
private fun Hardware(parts: List<MachineControl>, send: (MachineAction) -> Unit) {
    parts.singleOrNull()?.let { only ->
        StageGo(hardwareTitle(only), { send(only.action) })
        return
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
        parts.forEach { part ->
            val title = hardwareTitle(part)
            // Side by side, how much is all that tells them apart.
            val coin = (part.role as? MachineControl.Role.Hardware)?.kind as? HardwareKind.CoinSlot
            StageAside(
                coin?.let { yen(it.yen) } ?: title,
                { send(part.action) },
                Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = title },
                isShared = true,
            )
        }
    }
}
