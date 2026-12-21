package app.tuji.android.scenes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.GlossToken
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.PracticeMode
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.PracticeStep
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneMachine
import app.tuji.android.core.scenes.ScenePracticeSession
import app.tuji.android.core.scenes.SceneProgressStore
import app.tuji.android.core.scenes.ScenePracticeSession.Phase
import app.tuji.android.core.scenes.ScenePracticeSession.QuestionPhase
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SceneStatus
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.core.scenes.StageReply
import app.tuji.android.core.scenes.StageRoute
import app.tuji.android.core.scenes.StageStep
import app.tuji.android.core.scenes.practised

/**
 * 場面練習 itself: one 問句 at a time on its stage, then the summary. The
 * screen renders `ScenePracticeSession.phase`; every decision about what comes
 * next is in the session.
 */
@Composable
fun ScenePracticeScreen(
    scenes: Scenes,
    sceneId: SceneId,
    routeId: String?,
    ownerId: String?,
    language: UiLanguage,
    isMember: Boolean,
    onClose: () -> Unit,
    onDone: () -> Unit,
    onUnlock: () -> Unit,
    relatedWords: (List<String>) -> List<SceneWord> = { emptyList() },
    onOpenWord: (String) -> Unit = {},
    /** 走一遍's row for the 完成頁, or nothing; the host decides whether it is there. */
    walkRow: @Composable (PracticeScene, Modifier) -> Unit = { _, _ -> },
) {
    // The catalogue is read once, to start (or find) the pass; from then on the
    // pass's own 場面 is the one on screen, whatever arrives meanwhile.
    val ownerEpoch = remember(sceneId, routeId, ownerId) {
        scenes.sessions.switchOwner(ownerId)
        scenes.progress.ownerVersion.value
    }
    val readable by scenes.progress.readable.collectAsState()
    if (!readable) {
        BackHandler(onBack = onClose)
        Column(Modifier.fillMaxSize().background(TujiColor.Paper).verticalScroll(rememberScrollState()).padding(TujiSpace.S4)) {
            Text(stringResource(R.string.scene_progress_read_error), style = TujiType.bodyStrong, color = TujiColor.Ink)
            SceneCall(stringResource(R.string.scene_progress_retry), { ownerId?.let {
                scenes.progress.retryRead(it, ownerEpoch)
            } }, modifier = Modifier.testTag("scene-progress-retry"))
            SceneCall(stringResource(R.string.scene_back), onClose)
        }
        return
    }
    val session = remember(sceneId, routeId, ownerId, ownerEpoch, readable) {
        scenes.catalog.value.scene(sceneId)?.takeIf { it.media.isReady }?.let { scenes.sessions.sessionIfReadable(it, routeId, ownerId, ownerEpoch) }
    }
    if (session == null) {
        // Not on the phone (yet): back to its page, which says why.
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val scene = session.scene
    val phase by session.phase.collectAsState()
    val saveStatus by scenes.progress.saveStatus.collectAsState()
    val retrySave = { ownerId?.let { scenes.progress.retrySave(it, ownerEpoch) }; Unit }
    // Walked in already when coming back to a pass in progress from a word page.
    var entered by remember {
        val now = session.phase.value
        mutableStateOf(now is Phase.Practising && (now.step > 0 || now.question !is QuestionPhase.Presenting))
    }
    val audio = remember(session) { scenes.audio(ownerId) }
    DisposableEffect(audio) { onDispose { audio.close() } }
    val close = {
        if (scenes.sessions.end(session)) onClose()
    }
    BackHandler(onBack = close)

    when (val now = phase) {
        is Phase.Finished -> Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
            SceneSaveWarning(saveStatus, retrySave)
            Box(Modifier.weight(1f)) {
                SceneDoneScreen(
                    scenes, scene, now.summary, language, isMember,
                    onLook = close,
                    onDone = { if (scenes.sessions.end(session)) onDone() },
                    onUnlock = onUnlock,
                    walkRow = walkRow,
                )
            }
        }
        is Phase.Practising -> {
            val step = session.steps[now.step]
            val question = scene.questions[step.questionIndex]
            Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
                SceneSaveWarning(saveStatus, retrySave)
                TopBar(session, now, close)
                session.safetyAfterAttempt?.let { SafetyAfterAttemptBanner(it.resolved(language)) }
                val stageStep = scene.stageStep(question.id)
                val route = session.route
                key(now.step) {
                    StagedQuestion(scenes, audio, session, scene, now.step, step, question, stageStep, now.question, route, entered, language, if (now.question is QuestionPhase.Revealed) relatedWords(question.wordIds.filter { session.canOpenRelatedWord(session.currentAttempt, it) }) else emptyList(), onOpenWord,
                        playLine = { token, spoken, rate -> session.playbackLease(token)?.let { audio.play(spoken, scene, rate, it) } }) { entered = true }
                }
            }
        }
    }
}

/** Keep unsaved progress visible on both the question and completion pages. */
@Composable
internal fun SceneSaveWarning(status: SceneProgressStore.SaveStatus, onRetry: () -> Unit) {
    if (status == SceneProgressStore.SaveStatus.Saved) return
    Column(Modifier.fillMaxWidth().heightIn(max = 72.dp).verticalScroll(rememberScrollState()).padding(horizontal = TujiSpace.S4)
        .semantics { liveRegion = LiveRegionMode.Polite }.testTag("scene-save-warning")) {
        Text(stringResource(if (status == SceneProgressStore.SaveStatus.Conflict) R.string.scene_save_conflict else R.string.scene_save_failed),
            style = TujiType.bodySmStrong, color = TujiColor.Ink)
        SceneCall(stringResource(R.string.scene_progress_retry), onRetry, modifier = Modifier.testTag("scene-save-retry"))
    }
}

/** Outside the answer scroll: appears immediately and stays reachable at large font sizes. */
@Composable
internal fun SafetyAfterAttemptBanner(text: String) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // A bounded scroll area keeps long localized guidance and the rest of the screen reachable.
        val maxBannerHeight = minOf(160.dp, maxHeight * 0.35f)
        Text(
            text,
            style = TujiType.bodySmStrong,
            color = TujiColor.Ink,
            modifier = Modifier.fillMaxWidth().heightIn(max = maxBannerHeight)
                .background(TujiColor.Paper2).verticalScroll(rememberScrollState())
                .semantics { liveRegion = LiveRegionMode.Polite }.testTag("scene-safety-guidance")
                .padding(TujiSpace.S3),
        )
    }
}

@Composable
private fun TopBar(session: ScenePracticeSession, phase: Phase.Practising, onClose: () -> Unit) {
    val revealed = phase.question is QuestionPhase.Revealed
    val review = session.steps[phase.step].mode == PracticeMode.Review
    Row(Modifier.fillMaxWidth().height(44.dp).padding(start = TujiSpace.S2, end = TujiSpace.S3), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val closeLabel = stringResource(if (review) R.string.scene_end_review else R.string.scene_end_practice)
        Box(Modifier.size(44.dp).tujiClickable(onClick = onClose).semantics { contentDescription = closeLabel }, contentAlignment = Alignment.Center) {
            TujiGlyph.Close(size = 20.dp)
        }
        SceneSegments(
            session.steps.indices.map { i ->
                when {
                    session.isSkippedStep(i) -> Segment.Todo
                    i < phase.step || (i == phase.step && revealed) -> Segment.Done
                    i == phase.step -> Segment.Current
                    else -> Segment.Todo
                }
            },
            Modifier.weight(1f),
            spacing = 4.dp,
        )
        Text("${phase.step + 1} / ${session.steps.size}", style = TujiType.label, color = TujiColor.Ink2)
    }
}

@Composable
internal fun StagedQuestion(
    scenes: Scenes,
    audio: Scenes.Audio,
    session: ScenePracticeSession,
    scene: PracticeScene,
    stepIndex: Int,
    step: PracticeStep,
    question: SceneQuestion,
    stage: StageStep?,
    phase: QuestionPhase,
    route: StageRoute?,
    entered: Boolean,
    language: UiLanguage,
    related: List<SceneWord>,
    onOpenWord: (String) -> Unit,
    playLine: (ScenePracticeSession.Attempt, SpokenLine, Float) -> Unit,
    onEnter: () -> Unit,
) {
    var line by remember { mutableStateOf<SpokenLine?>(null) }
    var subtitles by remember { mutableStateOf(false) }
    // From the session, so coming back from a word page still shows what the reply did.
    var chosen by remember { mutableStateOf(session.chosenReply(stepIndex)?.let { id -> stage?.replies?.firstOrNull { it.id == id } }) }
    var glossed by remember { mutableStateOf<GlossToken?>(null) }
    val attempt = remember(session, stepIndex) { session.currentAttempt }
    var contextConfirmed by remember(attempt) {
        mutableStateOf(session.isBeforeQuestionConfirmed(attempt))
    }
    var machine by remember { mutableStateOf(session.currentMachine) }
    val revealed = phase is QuestionPhase.Revealed
    val tried = (phase as? QuestionPhase.AnsweredWrong)?.tried.orEmpty()
    fun play(spoken: SpokenLine, rate: Float = 1f) {
        if (!session.isCurrentAttempt(attempt)) return
        line = spoken
        playLine(attempt, spoken, rate)
    }
    LaunchedEffect(entered, contextConfirmed) {
        if ((entered || route == null) && contextConfirmed && line == null) step.phrasing.spoken?.let { play(it) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelMax = maxOf(200.dp, maxHeight - 150.dp)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (stage != null) {
                    val props = stage.props.orEmpty().let { base -> base + chosen?.show.orEmpty().filter { it !in base } }
                    StageBackdropView(scenes, stage.background, props, stage.card, scene.media, Modifier.fillMaxSize())
                    if (entered) stage.note?.let {
                        Text(
                            it.resolved(language),
                            style = TujiType.bodySmStrong,
                            color = TujiColor.Paper,
                            modifier = Modifier.padding(TujiSpace.S3).background(TujiColor.Ink.copy(alpha = 0.78f)).padding(horizontal = TujiSpace.S3, vertical = TujiSpace.S2),
                        )
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().heightIn(max = panelMax).background(TujiColor.Paper).verticalScroll(rememberScrollState(), reverseScrolling = false).padding(TujiSpace.S3),
                verticalArrangement = Arrangement.spacedBy(TujiSpace.S3),
            ) {
                if (!entered && route != null) {
                    Text(stringResource(R.string.scene_this_time), style = TujiType.label, color = TujiColor.Ink2)
                    Text(route.intent.resolved(language), style = TujiType.h3, color = TujiColor.Ink)
                    SceneCall(route.enter.resolved(language), onEnter)
                    return@Column
                }
                if (!contextConfirmed) {
                    question.beforeQuestion?.let { context ->
                        Text(context.resolved(language), style = TujiType.bodySmStrong, color = TujiColor.Ink2,
                            modifier = Modifier.testTag("scene-before-question"))
                    }
                    SceneCall(stringResource(R.string.scene_continue), {
                        if (session.confirmBeforeQuestion(attempt)) contextConfirmed = true
                    }, modifier = Modifier.testTag("scene-confirm-context"))
                    return@Column
                }
                if (phase is QuestionPhase.Skipped) {
                    Text(stringResource(R.string.scene_skipped_message), style = TujiType.bodyStrong, color = TujiColor.Ink)
                    SceneCall(stringResource(if (session.position?.let { it.first == it.second } == true) R.string.scene_see_result else R.string.scene_next), { session.next(attempt) })
                    return@Column
                }
                question.beforeQuestion?.let { context ->
                    Text(context.resolved(language), style = TujiType.bodySmStrong, color = TujiColor.Ink2,
                        modifier = Modifier.testTag("scene-before-question"))
                }
                when (question.kind) {
                    SceneQuestion.Kind.Listening -> {
                        val shown = line ?: step.phrasing.spoken
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(speakerLabel(step.phrasing.speaker), style = TujiType.label, color = TujiColor.Ink2)
                            if (step.mode == PracticeMode.Review) Text("· " + stringResource(R.string.scene_review), style = TujiType.label, color = TujiColor.Ink2)
                        }
                        if (shown != null && (subtitles || revealed)) {
                            GlossedLine(shown.text, if (revealed) scene.gloss(shown.text) else null, TujiType.h3) { glossed = it }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                            step.phrasing.spoken?.let { original -> ScenePill(stringResource(R.string.scene_replay), { play(original) }) }
                            if (!revealed) {
                                ScenePill(stringResource(R.string.scene_say_again), { session.askAgain(attempt)?.let { play(it) } })
                                shown?.let { ScenePill(stringResource(R.string.scene_slow), { if (session.noteHint(attempt)) play(it, 0.8f) }) }
                                ScenePill(stringResource(R.string.scene_subtitles), {
                                    if (subtitles) {
                                        if (session.isCurrentAttempt(attempt)) subtitles = false
                                    } else if (session.noteHint(attempt)) subtitles = true
                                }, pressed = subtitles)
                            }
                        }
                        step.phrasing.screen?.takeIf { it.interaction == app.tuji.android.core.scenes.ScreenMock.Interaction.ContextOnly }?.let { screen ->
                            ContextScreenView(screen, if (revealed) question.correctChoice?.id else null)
                        }
                        if (!revealed && stage != null) {
                            chosen?.takeIf { "reply:" + it.id in tried }?.let { Result(it.result, fits = false, language) }
                            Text(
                                stringResource(if (stage.replies.orEmpty().any { !it.isSpoken }) R.string.scene_what_do else R.string.scene_what_say),
                                style = TujiType.h3,
                                color = TujiColor.Ink,
                            )
                            stage.replies(step.phrasing.id).forEach { reply ->
                                val missed = "reply:" + reply.id in tried
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 56.dp)
                                        .background(TujiColor.Paper2)
                                        .border(3.dp, if (missed) TujiColor.Alert else TujiColor.Paper2)
                                        .tujiClickable(enabled = !missed) {
                                            if (session.reply(attempt, reply.id)) {
                                                chosen = reply
                                                if (reply.isSpoken) session.playbackLease(attempt)?.let { audio.say(reply, scene, it) }
                                            }
                                        }
                                        .padding(horizontal = TujiSpace.S3, vertical = TujiSpace.S2),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    val ink = if (missed) TujiColor.Ink3 else TujiColor.Ink
                                    if (reply.isSpoken) {
                                        Text(reply.text, style = TujiType.h3, color = ink)
                                        Text(reply.meaning.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                                    } else {
                                        Text(reply.meaning.resolved(language), style = TujiType.h3, color = ink)
                                    }
                                }
                            }
                        } else if (!revealed) {
                            question.choices(step.phrasing.id).forEach { choice ->
                                val missed = choice.id in tried
                                Text(
                                    choice.text.resolved(language),
                                    style = TujiType.bodyStrong,
                                    color = if (missed) TujiColor.Ink3 else TujiColor.Ink,
                                    modifier = Modifier.fillMaxWidth().background(TujiColor.Paper2).border(3.dp, if (missed) TujiColor.Alert else TujiColor.Paper2)
                                        .tujiClickable(enabled = !missed) { session.answer(attempt, choice.id) }.padding(TujiSpace.S3),
                                )
                            }
                        }
                    }
                    SceneQuestion.Kind.Screen -> {
                        step.phrasing.spoken?.let { spoken ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                                Text(speakerLabel(step.phrasing.speaker), style = TujiType.label, color = TujiColor.Ink2, modifier = Modifier.weight(1f))
                                ScenePill(stringResource(R.string.scene_replay), { play(spoken) })
                                ScenePill(stringResource(R.string.scene_subtitles), {
                                    if (subtitles) {
                                        if (session.isCurrentAttempt(attempt)) subtitles = false
                                    } else if (session.noteHint(attempt)) subtitles = true
                                }, pressed = subtitles || revealed)
                            }
                            if (subtitles || revealed) Text(spoken.text, style = TujiType.bodyStrong, color = TujiColor.Ink)
                        }
                        val spec = stage?.machine
                        val running = machine
                        if (spec != null && running != null) {
                            MachineView(running, spec.brand) { action ->
                                session.machineAction(attempt, action)?.let { machine = it }
                            }
                            if (tried.isNotEmpty() && !revealed) {
                                if (question.beforeQuestion == null && !question.hasProtectedWords) Result(question.goal, fits = false, language)
                                Box(
                                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).background(TujiColor.Paper2).tujiClickable { session.resetMachine(attempt)?.let { machine = it } },
                                    contentAlignment = Alignment.Center,
                                ) { Text(stringResource(R.string.scene_restart), style = TujiType.bodyStrong, color = TujiColor.Ink) }
                            }
                        } else {
                            step.phrasing.screen?.let { screen ->
                                if (question.beforeQuestion == null && !question.hasProtectedWords && screen.interaction == null) Text(question.goal.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                                ScreenMockView(screen, tried, if (revealed) question.correctChoice?.id else null,
                                    if (screen.interaction == null) ({ id -> session.answer(attempt, id) }) else null)
                                if (screen.interaction == app.tuji.android.core.scenes.ScreenMock.Interaction.ReadOnly) {
                                    val incorrectState = stringResource(R.string.scene_choice_incorrect_state)
                                    val correctState = stringResource(R.string.scene_choice_correct_state)
                                    screen.choiceOrder.orEmpty().forEach { id ->
                                        val choice = requireNotNull(question.choices.firstOrNull { it.id == id })
                                        if (!revealed || choice.correct) {
                                            val missed = id in tried
                                            Text(choice.text.resolved(language), style = TujiType.bodyStrong,
                                                color = if (revealed) TujiColor.Paper else if (missed) TujiColor.Ink3 else TujiColor.Ink,
                                                modifier = Modifier.fillMaxWidth().background(if (revealed) TujiColor.Ink else TujiColor.Paper2)
                                                    .border(3.dp, if (revealed) TujiColor.Accumulation else if (missed) TujiColor.Alert else TujiColor.Paper2)
                                                    .tujiClickable(enabled = !missed && !revealed) { session.answer(attempt, id) }
                                                    .semantics { if (revealed) stateDescription = correctState else if (missed) stateDescription = incorrectState }
                                                    .padding(TujiSpace.S3))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!revealed) {
                    SceneCall(stringResource(R.string.scene_skip_question), { session.skip(attempt) }, modifier = Modifier.testTag("scene-skip-question"))
                }
                if (revealed) {
                    chosen?.let { Result(it.result, fits = true, language) }
                    if (question.kind != SceneQuestion.Kind.Screen || question.beforeQuestion == null) {
                        question.meaning?.let { Text(it.resolved(language), style = TujiType.bodySmStrong, color = TujiColor.Ink2) }
                    }
                    Text(question.explanation.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                    SceneWordList(related) { id -> if (session.canOpenRelatedWord(attempt, id)) onOpenWord(id) }
                    Row(Modifier.defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                        Text(stringResource(if (question.response.answer != null) R.string.scene_correct_answer else if (question.response.action == null) R.string.scene_you_can_say else R.string.scene_action), style = TujiType.label, color = TujiColor.Ink3)
                        Box(Modifier.weight(1f)) { if (question.response.answer != null) Text(requireNotNull(question.response.answer).resolved(language), modifier = Modifier.testTag("scene-response-answer"), style = TujiType.bodyStrong) else if (question.response.action != null) Text(requireNotNull(question.response.action).resolved(language), style = TujiType.bodyStrong) else GlossedLine(question.response.text, scene.gloss(question.response.text), TujiType.bodyStrong) { glossed = it } }
                        if (question.response.clip != null) ScenePlayButton(stringResource(R.string.scene_play_response), { session.playbackLease(attempt, response = true)?.let { audio.play(question.response, scene, it) } }, filled = false)
                    }
                    val last = session.position?.let { it.first == it.second } ?: true
                    SceneCall(stringResource(if (last) R.string.scene_see_result else R.string.scene_next), { session.next(attempt) })
                }
            }
        }
    }
    GlossSheet(glossed, language) { glossed = null }
}

/** What happened after the traveller acted: plain when it went the way the trip wanted, marked when not. */
@Composable
private fun Result(text: LocalizedText, fits: Boolean, language: UiLanguage) {
    Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
        Box(Modifier.width(3.dp).heightIn(min = 24.dp).background(if (fits) TujiColor.Accumulation else TujiColor.Alert))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text.resolved(language), style = TujiType.bodyStrong, color = TujiColor.Ink)
            if (!fits) Text(stringResource(R.string.scene_try_again), style = TujiType.bodySm, color = TujiColor.Ink2)
        }
    }
}

// MARK: - 練完

@Composable
private fun SceneDoneScreen(
    scenes: Scenes,
    scene: PracticeScene,
    summary: ScenePracticeSession.Summary,
    language: UiLanguage,
    isMember: Boolean,
    onLook: () -> Unit,
    onDone: () -> Unit,
    onUnlock: () -> Unit,
    walkRow: @Composable (PracticeScene, Modifier) -> Unit,
) {
    val book by scenes.progress.book.collectAsState()
    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = TujiSpace.S4).padding(top = TujiSpace.S4)) {
            Text(stringResource(R.string.scene_practice), style = TujiType.label, color = TujiColor.Ink2)
            Text(if (summary.pendingSkipped > 0) stringResource(R.string.scene_skipped_summary) else stringResource(R.string.scene_finished, scene.title.resolved(language)), style = TujiType.h2, color = TujiColor.Ink, modifier = Modifier.padding(top = 6.dp))
            val flags = scene.practised(book)
            Row(Modifier.padding(top = TujiSpace.S3), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
                SceneSegments(practisedSegments(flags), Modifier.weight(1f))
                Text("${flags.count { it }} / ${flags.size}", style = TujiType.bodySmStrong, color = TujiColor.Accumulation)
            }
            Column(Modifier.padding(top = TujiSpace.S3)) {
                SceneRule()
                summary.results.forEach { result ->
                    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                        OneLine(result.question.meaning?.resolved(language).orEmpty(), TujiType.bodySmStrong, TujiColor.Ink2, Modifier.weight(1f))
                        if (result.usedHint && result.wrongTries == 0) {
                            Text(stringResource(R.string.scene_used_hint), style = TujiType.label, color = TujiColor.Ink2, modifier = Modifier.background(TujiColor.Paper2).padding(horizontal = TujiSpace.S2, vertical = 3.dp))
                        }
                        if (result.wrongTries > 0) {
                            Row(Modifier.background(TujiColor.Paper2)) {
                                Box(Modifier.width(3.dp).height(24.dp).background(TujiColor.Alert))
                                Text(stringResource(R.string.scene_wrong_times, result.wrongTries), style = TujiType.label, color = TujiColor.Ink2, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                    }
                    SceneRule()
                }
                val back = summary.results.count { it.comesBack }
                if (back > 0) {
                    Text(stringResource(R.string.scene_back_tomorrow, back), style = TujiType.label, color = TujiColor.Ink2, modifier = Modifier.padding(top = TujiSpace.S2))
                }
            }
            if (!isMember) {
                Column(Modifier.padding(top = 12.dp).border(1.dp, TujiColor.Rule).padding(TujiSpace.S3), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.scene_lifetime), style = TujiType.label, color = TujiColor.Ink2)
                    Text(stringResource(R.string.scene_member_offer), style = TujiType.bodySm, color = TujiColor.Ink)
                    Box(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).background(TujiColor.Ink).tujiClickable(onClick = onUnlock),
                        contentAlignment = Alignment.Center,
                    ) { Text(stringResource(R.string.scene_see_lifetime), style = TujiType.bodyStrong, color = TujiColor.Paper) }
                }
            }
            walkRow(scene, Modifier.padding(top = TujiSpace.S3))
        }
        Column(Modifier.padding(horizontal = TujiSpace.S4).padding(bottom = TujiSpace.S3)) {
            Box(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).tujiClickable(onClick = onLook), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.scene_look), style = TujiType.label, color = TujiColor.Ink2)
            }
            SceneCall(stringResource(R.string.scene_done), onDone, trailing = null)
        }
    }
}
