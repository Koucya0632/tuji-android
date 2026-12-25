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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.GlossToken
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.PracticeMode
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.PracticeStep
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneMachine
import app.tuji.android.core.scenes.ScenePracticeSession
import app.tuji.android.core.scenes.ScenePracticeSession.Phase
import app.tuji.android.core.scenes.ScenePracticeSession.QuestionPhase
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SceneScore
import app.tuji.android.core.scenes.SceneStatus
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.core.scenes.StageReply
import app.tuji.android.core.scenes.StageRoute
import app.tuji.android.core.scenes.StageStep
import app.tuji.android.core.scenes.practised
import kotlinx.coroutines.delay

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
    var pass by remember(sceneId, routeId) {
        mutableStateOf(scenes.catalog.value.scene(sceneId)?.takeIf { it.media.isReady }?.let { scenes.sessions.session(it, routeId) })
    }
    val session = pass
    if (session == null) {
        // Not on the phone (yet): back to its page, which says why.
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val scene = session.scene
    val phase by session.phase.collectAsState()
    // Walked in already when coming back to a pass in progress from a word page.
    var entered by remember {
        val now = session.phase.value
        mutableStateOf(now is Phase.Practising && (now.step > 0 || now.question !is QuestionPhase.Presenting))
    }
    DisposableEffect(Unit) { onDispose { scenes.stop() } }
    val close = {
        scenes.sessions.end()
        onClose()
    }
    BackHandler(onBack = close)

    when (val now = phase) {
        is Phase.Finished -> SceneDoneScreen(
            scenes, scene, now.summary, language, isMember,
            onRetry = { scenes.sessions.retry(now.summary)?.let { pass = it } },
            onLook = close,
            onDone = {
                scenes.sessions.end()
                onDone()
            },
            onUnlock = onUnlock,
            walkRow = walkRow,
        )
        is Phase.Practising -> {
            val step = session.steps[now.step]
            val question = scene.questions[step.questionIndex]
            Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
                TopBar(session, now, close)
                val stageStep = scene.stageStep(question.id)
                val route = session.route
                key(now.step) {
                    StagedQuestion(scenes, session, scene, now.step, step, question, stageStep, now.question, route, entered, language, relatedWords(question.wordIds), onOpenWord) { entered = true }
                }
            }
        }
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
private fun StagedQuestion(
    scenes: Scenes,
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
    onEnter: () -> Unit,
) {
    var line by remember { mutableStateOf<SpokenLine?>(null) }
    var subtitles by remember { mutableStateOf(false) }
    // From the session, so coming back from a word page still shows what the reply did.
    var chosen by remember { mutableStateOf(session.chosenReply(stepIndex)?.let { id -> stage?.replies?.firstOrNull { it.id == id } }) }
    var glossed by remember { mutableStateOf<GlossToken?>(null) }
    var machine by remember { mutableStateOf<SceneMachine?>(stage?.machine?.makeMachine()) }
    val revealed = phase is QuestionPhase.Revealed
    val tried = (phase as? QuestionPhase.AnsweredWrong)?.tried.orEmpty()
    // The line and what it asks are given away only after a second miss.
    val explains = tried.size > 1
    // The line has been heard to its end, so the replies may show. Before that they would say what it is about.
    var heard by remember { mutableStateOf(false) }
    var listens by remember { mutableIntStateOf(0) }
    var showsMeaning by remember { mutableStateOf(false) }
    val waits = !revealed && !heard && step.phrasing.spoken != null
    // Which play of the clerk's line is on, 0 when none is.
    var speaking by remember { mutableIntStateOf(0) }
    var plays by remember { mutableIntStateOf(0) }
    // How much of the photo's top the strip and the note cover.
    var coveredTop by remember { mutableIntStateOf(0) }
    fun play(spoken: SpokenLine, rate: Float = 1f, onEnd: () -> Unit = {}) {
        line = spoken
        plays += 1
        val mine = plays
        speaking = mine
        scenes.play(spoken, scene, rate) {
            if (speaking == mine) speaking = 0
            onEnd()
        }
    }
    LaunchedEffect(speaking) {
        if (speaking == 0) return@LaunchedEffect
        delay(10_000)
        speaking = 0
    }
    // Play `spoken` with the replies out of sight until it ends.
    fun listen(spoken: SpokenLine) {
        heard = false
        listens += 1
        play(spoken) { heard = true }
    }
    LaunchedEffect(entered) {
        if ((entered || route == null) && line == null) step.phrasing.spoken?.let { listen(it) }
    }
    // A phone call or another app can end a clip without a word about it. The longest one is under 6 seconds.
    LaunchedEffect(listens) {
        if (listens == 0) return@LaunchedEffect
        delay(10_000)
        heard = true
    }
    // Hear it again. The first time with nothing else to go by.
    fun missed(isFirst: Boolean) {
        step.phrasing.spoken?.let { if (isFirst) listen(it) else play(it) }
    }
    // Laid out all along, so the photo keeps its size when they show.
    val hidden = if (waits) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelMax = maxOf(200.dp, maxHeight - 150.dp)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (stage != null) {
                    val props = session.props(stage).let { base -> base + chosen?.takeIf { revealed || explains }?.show.orEmpty().filter { it !in base } }
                    val answer = chosen?.answer?.takeIf { revealed }
                    val clerk = scene.media.backdrop(stage.background).counterEdge?.let {
                        StageClerk(
                            pose = if (revealed) ClerkPose.Nod else if (tried.isEmpty()) ClerkPose.Listen else ClerkPose.Confused,
                            bubble = when {
                                answer != null -> StageClerk.Bubble.Answer(answer, answer.meaning.resolved(language))
                                speaking != 0 && step.phrasing.speaker in listOf(Phrasing.Speaker.Clerk, Phrasing.Speaker.Staff) -> StageClerk.Bubble.Speaking
                                else -> null
                            },
                        )
                    }
                    StageBackdropView(
                        scenes, stage.background, props, stage.card, scene.media, Modifier.fillMaxSize(),
                        away = chosen?.hide?.takeIf { revealed }.orEmpty().toSet(),
                        clerk = clerk,
                        topInset = if (entered) coveredTop else 0,
                    )
                    if (entered) Column(Modifier.onSizeChanged { coveredTop = it.height }) {
                        route?.let { IntentStrip(it.intent.resolved(language)) }
                        stage.note?.let {
                            Text(
                                it.resolved(language),
                                style = TujiType.bodySmStrong,
                                color = TujiColor.Paper,
                                modifier = Modifier.padding(TujiSpace.S3).background(TujiColor.Ink.copy(alpha = 0.78f)).padding(horizontal = TujiSpace.S3, vertical = TujiSpace.S2),
                            )
                        }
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
                when (question.kind) {
                    SceneQuestion.Kind.Listening -> {
                        val shown = line ?: step.phrasing.spoken
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(speakerLabel(step.phrasing.speaker), style = TujiType.label, color = TujiColor.Ink2)
                            if (step.mode == PracticeMode.Review) Text("· " + stringResource(R.string.scene_review), style = TujiType.label, color = TujiColor.Ink2)
                        }
                        if (shown != null && (subtitles || explains || revealed)) {
                            GlossedLine(shown.text, if (revealed) scene.gloss(shown.text) else null, TujiType.h3) { glossed = it }
                        }
                        Row(hidden.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                            step.phrasing.spoken?.let { original -> ScenePill(stringResource(R.string.scene_replay), { play(original) }) }
                            if (!revealed) {
                                ScenePill(stringResource(R.string.scene_say_again), { session.askAgain()?.let { play(it) } })
                                shown?.let { ScenePill(stringResource(R.string.scene_slow), { session.noteHint(); play(it, 0.8f) }) }
                                ScenePill(stringResource(R.string.scene_subtitles), {
                                    subtitles = !subtitles
                                    if (subtitles) session.noteHint()
                                }, pressed = subtitles)
                            }
                        }
                        Box {
                            Column(hidden, verticalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
                                if (!revealed && stage != null) {
                                    if (explains) chosen?.let {
                                        question.meaning?.let { asked -> Text(askedLabel(step.phrasing.speaker, asked.resolved(language)), style = TujiType.bodyStrong, color = TujiColor.Ink) }
                                        Result(it.result, fits = false, language, again = R.string.scene_choose_again)
                                    }
                                    if (tried.size == 1) Text(stringResource(R.string.scene_choose_again), style = TujiType.label, color = TujiColor.Ink2)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            stringResource(if (stage.replies.orEmpty().any { !it.isSpoken }) R.string.scene_what_do else R.string.scene_what_say),
                                            style = TujiType.h3,
                                            color = TujiColor.Ink,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (step.mode == PracticeMode.Review && stage.replies.orEmpty().any { it.isSpoken }) {
                                            ScenePill(stringResource(R.string.scene_show_meaning), {
                                                showsMeaning = !showsMeaning
                                                if (showsMeaning) session.noteMeaning()
                                            }, pressed = showsMeaning)
                                        }
                                    }
                                    stage.replies(step.phrasing.id).forEach { reply ->
                                        val missed = "reply:" + reply.id in tried
                                        Column(
                                            Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = 56.dp)
                                                .background(TujiColor.Paper2)
                                                .border(3.dp, if (missed) TujiColor.Alert else TujiColor.Paper2)
                                                .tujiClickable(enabled = !missed && !waits) {
                                                    chosen = reply
                                                    session.reply(reply)
                                                    if (!reply.fits) missed(isFirst = tried.isEmpty()) else if (reply.isSpoken) {
                                                        speaking = 0
                                                        scenes.say(reply, scene)
                                                    }
                                                }
                                                .padding(horizontal = TujiSpace.S3, vertical = TujiSpace.S2),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            val ink = if (missed) TujiColor.Ink3 else TujiColor.Ink
                                            if (reply.isSpoken) {
                                                Text(reply.text, style = TujiType.h3, color = ink)
                                                // A review gives the Japanese alone, as the shop does.
                                                if (step.mode != PracticeMode.Review || showsMeaning) {
                                                    Text(reply.prompt(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                                                }
                                            } else {
                                                Text(reply.prompt(language), style = TujiType.h3, color = ink)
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
                                                .tujiClickable(enabled = !missed && !waits) {
                                                    session.answer(choice.id)
                                                    if (!choice.correct) missed(isFirst = tried.isEmpty())
                                                }.padding(TujiSpace.S3),
                                        )
                                    }
                                }
                            }
                            if (waits) ListenFirst(again = tried.isNotEmpty(), Modifier.align(Alignment.Center))
                        }
                    }
                    SceneQuestion.Kind.Screen -> {
                        step.phrasing.spoken?.let { spoken ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                                Text(speakerLabel(step.phrasing.speaker), style = TujiType.label, color = TujiColor.Ink2, modifier = Modifier.weight(1f))
                                ScenePill(stringResource(R.string.scene_replay), { play(spoken) })
                                ScenePill(stringResource(R.string.scene_subtitles), {
                                    subtitles = !subtitles
                                    if (subtitles) session.noteHint()
                                }, pressed = subtitles || revealed)
                            }
                            if (subtitles || revealed) Text(spoken.text, style = TujiType.bodyStrong, color = TujiColor.Ink)
                        }
                        val spec = stage?.machine
                        val running = machine
                        if (spec != null && running != null) {
                            MachineView(running, spec.brand) { action ->
                                val next = running.send(action)
                                machine = next
                                next.outcome?.let { session.finish(it, spec.fits(it)) }
                            }
                            if (tried.isNotEmpty() && !revealed) {
                                Result(question.goal, fits = false, language)
                                Box(
                                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).background(TujiColor.Paper2).tujiClickable { machine = spec.makeMachine() },
                                    contentAlignment = Alignment.Center,
                                ) { Text(stringResource(R.string.scene_restart), style = TujiType.bodyStrong, color = TujiColor.Ink) }
                            }
                        } else {
                            step.phrasing.screen?.let { screen ->
                                Text(question.goal.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                                ScreenMockView(screen, tried, if (revealed) question.correctChoice?.id else null) { session.answer(it) }
                            }
                        }
                    }
                }
                if (revealed) {
                    chosen?.takeIf { it.isSpoken }?.let { reply ->
                        ReplyReadAlong(scenes, scene, reply, onTakeOver = { speaking = 0 }) { glossed = it }
                    }
                    chosen?.let { Result(it.result, fits = true, language) }
                    question.meaning?.let { Text(it.resolved(language), style = TujiType.bodySmStrong, color = TujiColor.Ink2) }
                    Text(question.explanation.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                    SceneWordList(related, onOpenWord)
                    // The same line is already on the panel, as the reply they gave.
                    if (chosen?.text != question.response.text) {
                        Row(Modifier.defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                            Text(stringResource(R.string.scene_you_can_say), style = TujiType.label, color = TujiColor.Ink3)
                            Box(Modifier.weight(1f)) { GlossedLine(question.response.text, scene.gloss(question.response.text), TujiType.bodyStrong) { glossed = it } }
                            if (question.response.clip != null) ScenePlayButton(stringResource(R.string.scene_play_response), {
                                speaking = 0
                                scenes.play(question.response, scene)
                            }, filled = false)
                        }
                    }
                    val last = session.position?.let { it.first == it.second } ?: true
                    SceneCall(stringResource(if (last) R.string.scene_see_result else R.string.scene_next), { session.next() })
                }
            }
        }
    }
    GlossSheet(glossed, language) { glossed = null }
}

/** What the traveller is after, in sight for the whole trip: the replies are judged by it. Two lines, or all of it when tapped. */
@Composable
private fun IntentStrip(intent: String) {
    var whole by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(TujiColor.Ink).tujiClickable { whole = !whole }.defaultMinSize(minHeight = 44.dp).padding(horizontal = TujiSpace.S3, vertical = TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.scene_you_want), style = TujiType.label, color = TujiColor.Current)
        Text(intent, style = TujiType.bodySmStrong, color = TujiColor.Paper, maxLines = if (whole) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
    }
}

/** In the replies' place while the line plays. */
@Composable
private fun ListenFirst(again: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(TujiSpace.S1)) {
        Text(stringResource(if (again) R.string.scene_listen_again else R.string.scene_listen_first), style = TujiType.h2, color = TujiColor.Ink)
        Text(stringResource(if (again) R.string.scene_listen_again_note else R.string.scene_listen_first_note), style = TujiType.bodySm, color = TujiColor.Ink2, textAlign = TextAlign.Center)
    }
}

@Composable
private fun askedLabel(speaker: Phrasing.Speaker, meaning: String): String = stringResource(
    when (speaker) {
        Phrasing.Speaker.Clerk -> R.string.scene_asked_clerk
        Phrasing.Speaker.Staff -> R.string.scene_asked_staff
        Phrasing.Speaker.Register -> R.string.scene_asked_register
        Phrasing.Speaker.Screen -> R.string.scene_asked_screen
    },
    meaning,
)

/** What happened after the traveller acted: plain when it went the way the trip wanted, marked when not. */
@Composable
private fun Result(text: LocalizedText, fits: Boolean, language: UiLanguage, again: Int = R.string.scene_try_again) {
    Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
        Box(Modifier.width(3.dp).heightIn(min = 24.dp).background(if (fits) TujiColor.Accumulation else TujiColor.Alert))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text.resolved(language), style = TujiType.bodyStrong, color = TujiColor.Ink)
            if (!fits) Text(stringResource(again), style = TujiType.bodySm, color = TujiColor.Ink2)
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
    onRetry: () -> Unit,
    onLook: () -> Unit,
    onDone: () -> Unit,
    onUnlock: () -> Unit,
    walkRow: @Composable (PracticeScene, Modifier) -> Unit,
) {
    val book by scenes.progress.book.collectAsState()
    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = TujiSpace.S4).padding(top = TujiSpace.S4)) {
            Text(stringResource(R.string.scene_practice), style = TujiType.label, color = TujiColor.Ink2)
            Text(stringResource(R.string.scene_finished, scene.title.resolved(language)), style = TujiType.h2, color = TujiColor.Ink, modifier = Modifier.padding(top = 6.dp))
            val score = summary.score
            if (score != null) {
                ScoreLine(score, summary)
            } else {
                val flags = scene.practised(book)
                Row(Modifier.padding(top = TujiSpace.S3), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
                    SceneSegments(practisedSegments(flags), Modifier.weight(1f))
                    Text("${flags.count { it }} / ${flags.size}", style = TujiType.bodySmStrong, color = TujiColor.Accumulation)
                }
            }
            Column(Modifier.padding(top = TujiSpace.S3)) {
                SceneRule()
                summary.results.forEach { result ->
                    ResultRow(result, language) { scenes.play(it, scene) }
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
            val missed = summary.results.count { it.canRetry }
            if (missed > 0) {
                SceneCall(stringResource(R.string.scene_retry_missed, missed), onRetry)
                Row {
                    TextAction(stringResource(R.string.scene_look), onLook, Modifier.weight(1f))
                    TextAction(stringResource(R.string.scene_done), onDone, Modifier.weight(1f))
                }
            } else {
                TextAction(stringResource(R.string.scene_look), onLook, Modifier.fillMaxWidth())
                SceneCall(stringResource(R.string.scene_done), onDone, trailing = null)
            }
        }
    }
}

@Composable
private fun TextAction(title: String, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.defaultMinSize(minHeight = 44.dp).tujiClickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(title, style = TujiType.label, color = TujiColor.Ink2)
    }
}

@Composable
private fun ScoreLine(score: SceneScore, summary: ScenePracticeSession.Summary) {
    Column(Modifier.padding(top = TujiSpace.S3), verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
        Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
            Text("${score.understood}", style = TujiType.h1.copy(fontSize = 56.sp, lineHeight = 60.sp), color = TujiColor.Accumulation, modifier = Modifier.alignByBaseline())
            Text(
                stringResource(if (summary.isRetry) R.string.scene_score_now else R.string.scene_score_first),
                style = TujiType.h3,
                color = TujiColor.Ink,
                modifier = Modifier.alignByBaseline(),
            )
        }
        SceneSegments(practisedSegments(List(score.total) { it < score.understood }), Modifier.fillMaxWidth(), height = 8.dp)
        val before = summary.before
        Text(
            if (before != null) stringResource(R.string.scene_score_total_before, score.total, before) else stringResource(R.string.scene_score_total, score.total),
            style = TujiType.bodySm,
            color = TujiColor.Ink2,
        )
    }
}

/** One 問句 to hear again: what was said, what it asks, how it went. */
@Composable
private fun ResultRow(result: ScenePracticeSession.QuestionResult, language: UiLanguage, play: (SpokenLine) -> Unit) {
    val line = result.line
    val listening = result.question.kind == SceneQuestion.Kind.Listening
    Row(
        Modifier.fillMaxWidth().tujiClickable(enabled = line != null) { line?.let(play) }.defaultMinSize(minHeight = 60.dp).padding(vertical = TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(44.dp).background(if (result.needsAnotherLook) TujiColor.Current else TujiColor.AccumulationSoft), contentAlignment = Alignment.Center) {
            if (line != null) TujiGlyph.Speaker(size = 20.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            line?.let { Text(it.text, style = TujiType.bodyStrong, color = TujiColor.Ink) }
            result.question.meaning?.let { Text(it.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2) }
        }
        Text(
            when {
                result.wrongTries > 0 && listening -> stringResource(R.string.scene_missed)
                result.wrongTries > 0 -> stringResource(R.string.scene_wrong_times, result.wrongTries)
                result.usedHint -> stringResource(R.string.scene_used_hint)
                else -> stringResource(if (listening) R.string.scene_understood else R.string.scene_correct)
            },
            style = TujiType.label,
            color = when {
                result.wrongTries > 0 -> TujiColor.Alert
                result.usedHint -> TujiColor.Ink2
                else -> TujiColor.Accumulation
            },
        )
    }
}
