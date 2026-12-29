package app.tuji.android.scenewalk

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tuji.android.R
import app.tuji.android.SceneWalkOpen
import app.tuji.android.assistant.ChatSentence
import app.tuji.android.assistant.ConversationStage
import app.tuji.android.assistant.ConversationStageLayout
import app.tuji.android.assistant.Dictation
import app.tuji.android.assistant.ShadowingButton
import app.tuji.android.assistant.ShadowingFeedback
import app.tuji.android.assistant.ShadowingRecorder
import app.tuji.android.assistant.rememberMicrophone
import app.tuji.android.core.design.MascotFigure
import app.tuji.android.core.design.MascotPose
import app.tuji.android.core.design.TujiBorder
import app.tuji.android.core.design.TujiButton
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiIndeterminateBar
import app.tuji.android.core.design.TujiPrompt
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.ChatOption
import app.tuji.android.core.model.ChatTargetText
import app.tuji.android.core.model.SceneWalkMessage
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.model.WalkPartner
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.scenewalk.SceneWalkModel.Failure
import app.tuji.android.scenewalk.SceneWalkModel.Outgoing
import app.tuji.android.scenewalk.SceneWalkModel.Ui
import app.tuji.android.scenewalk.SceneWalkModel.Work
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 場面走一遍 — the screen. iOS's `SceneWalkView`. [SceneWalkModel] holds the
 * walk; this draws it.
 *
 * Top: ✕ (a walk still going asks first), the 場面, the points this walk has
 * taken, and 履歷. Then the stage: the 場面's photo, Moira behind the counter,
 * her line in the box. The line starts closed — a walk practises listening —
 * and opens with 字幕. Below, the answer area: 重播、請再說一次、慢速、字幕;
 * what the person is here to do, until they first answer; Moira's three 回應;
 * and [SceneWalkAnswerBar].
 *
 * Every action is the model's. Nothing here decides what was used, what was
 * sent or what it cost.
 *
 * [voice] is the speaker [model] was built with: it says when she is talking.
 */
@Composable
fun SceneWalkScreen(
    model: SceneWalkModel,
    voice: MoiraVoice,
    catalog: SceneCatalog,
    uiLanguage: UiLanguage,
    onClose: () -> Unit,
    /** A saved walk's 場面 is not on the phone yet: ask for it. */
    onSceneMissing: (SceneId) -> Unit = {},
) {
    val ui by model.ui.collectAsStateWithLifecycle()
    val talking by voice.talking.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var fieldFocused by remember { mutableStateOf(false) }
    var assisting by rememberSaveable { mutableStateOf(false) }
    var readingLog by rememberSaveable { mutableStateOf(false) }
    var confirmingClose by rememberSaveable { mutableStateOf(false) }
    /** Why the last 結束 did not go through, until the line moves on or an answer goes out. */
    var endFailure by remember { mutableStateOf<Failure?>(null) }
    /** Why a 幫我表達 whose sheet was already closed did not come back; the same lifetime. */
    var assistFailure by remember { mutableStateOf<Failure?>(null) }
    val dictation = remember { Dictation(context, scope) }
    val recorder = remember { ShadowingRecorder(context, scope) }
    val shadowing by recorder.state.collectAsStateWithLifecycle()

    val state = ui.state
    val sceneId = SceneWalkLook.sceneId(model.open, state?.walk?.sceneId)
    // Looked up again only when it arrives: a walk keeps the version it began with.
    val sceneHere = sceneId?.let { catalog.scene(it)?.media?.isReady } == true
    val scene = remember(sceneId, sceneHere) { SceneWalkLook.scene(model.open, state?.walk?.sceneId, catalog) }
    LaunchedEffect(sceneId, sceneHere) { if (sceneId != null && !sceneHere) onSceneMissing(sceneId) }
    val language = scene?.destination?.language ?: TargetLanguage.JA
    val latest = ui.latestTurn
    // 跟讀 keys its result by line; Moira's newest is its place in the walk.
    val lineIndex = state?.messages?.indexOfLast { it.kind == "ai" } ?: 0
    val nameTag = "${partnerName(state?.partner ?: scene?.let(SceneWalkOffer::partner) ?: WalkPartner.Clerk, scene, uiLanguage)} · Moira"
    val title = state?.walk?.sceneTitle ?: scene?.title?.resolved(uiLanguage).orEmpty()
    val answerable = SceneWalkLook.answerable(ui)
    val log = SceneWalkLook.log(ui)
    val shadowMicrophone = rememberMicrophone(refused = { recorder.denied(lineIndex) })

    // First time in: start or read the walk. Back in front: what changed
    // meanwhile, including a reply whose wait ran out. Gone: Moira stops.
    LifecycleStartEffect(model) {
        val loading = scope.launch { model.load() }
        onStopOrDispose {
            loading.cancel()
            dictation.cancel()
            model.endDictation()
            recorder.cancel()
            model.leave()
        }
    }
    LaunchedEffect(latest?.id) {
        // A new line: 跟讀 on the last one is over, and so is a 結束 or 幫我表達 that did not go through.
        recorder.cancel()
        endFailure = null
        assistFailure = null
    }
    LaunchedEffect(ui.isWriting) {
        // Answering instead: the failed 結束 or 幫我表達 is no longer the last thing.
        if (ui.isWriting) {
            endFailure = null
            assistFailure = null
        }
    }

    fun stopDictation() {
        dictation.cancel()
        model.endDictation()
    }

    /** Her voice and a mic open at once would hear each other. */
    fun stopListening() {
        stopDictation()
        recorder.cancel()
    }

    fun replay() {
        stopListening()
        model.replay()
    }

    fun end() {
        stopDictation()
        endFailure = null
        scope.launch {
            model.end()
            val after = model.ui.value
            if (!after.isEnded && after.actionFailure != null) {
                endFailure = after.actionFailure
                model.clearActionFailure()
            }
        }
    }

    fun close() {
        when {
            state == null || ui.isEnded -> onClose()
            // 正在結束… is showing: asking again would offer what is already happening.
            ui.work == Work.Ending -> Unit
            else -> confirmingClose = true
        }
    }
    BackHandler(enabled = state != null && !ui.isEnded) { if (ui.work != Work.Ending) confirmingClose = true }

    val line: @Composable () -> Unit = {
        WalkLine(
            ui = ui,
            talking = talking > 0,
            shadowing = shadowing,
            lineIndex = lineIndex,
            onReplay = ::replay,
            onShadow = { turn ->
                if (shadowing.isActive(lineIndex)) {
                    recorder.stop()
                } else {
                    stopDictation()
                    voice.stop()
                    shadowMicrophone { recorder.start(lineIndex, turn.text, language, turn.furigana) }
                }
            },
        )
    }

    Column(Modifier.fillMaxSize().background(TujiColor.Paper).imePadding()) {
        WalkBar(
            title = title,
            spent = state?.walk?.spent,
            logEnabled = log.isNotEmpty(),
            onClose = ::close,
            onLog = { readingLog = true },
        )
        val phase = ui.phase
        when {
            phase is SceneWalkModel.Phase.Failed -> FailedState(phase.failure, Modifier.weight(1f)) { scope.launch { model.load() } }
            ui.isEnded -> SceneWalkRecapPage(model, ui, scene, uiLanguage, onClose, Modifier.weight(1f))
            else -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val stageHeight = maxHeight * ConversationStageLayout.HEIGHT_FRACTION
                Column(Modifier.fillMaxSize()) {
                    // The keyboard leaves no room for the stage: while typing, only her line stays.
                    if (fieldFocused) {
                        CompactLine(nameTag, line)
                    } else {
                        ConversationStage(
                            background = SceneWalkLook.background(scene, state?.walk?.routeId),
                            pose = SceneWalkLook.pose(ui),
                            nameTag = nameTag,
                            behindCounter = true,
                            modifier = Modifier.fillMaxWidth().height(stageHeight),
                            media = scene?.media ?: SceneMedia.Bundled,
                            line = line,
                        )
                    }
                    Answers(
                        ui = ui,
                        answerable = answerable,
                        modifier = Modifier.weight(1f),
                        onReplay = ::replay,
                        onAgain = {
                            stopDictation()
                            model.askAgain()
                        },
                        onSlow = {
                            stopListening()
                            model.playSlow()
                        },
                        onSubtitles = model::toggleSubtitles,
                        onFillExample = {
                            stopDictation()
                            model.setDraft(it)
                        },
                        onChoose = {
                            stopDictation()
                            focus.clearFocus()
                            model.choose(it)
                        },
                    )
                    SceneWalkAnswerBar(
                        model = model,
                        ui = ui,
                        answerable = answerable,
                        dictation = dictation,
                        language = language,
                        endFailure = endFailure,
                        assistFailure = assistFailure,
                        scope = scope,
                        onFieldFocus = { focused ->
                            fieldFocused = focused
                            // Typing takes the field over from the mic.
                            if (focused) stopDictation()
                        },
                        beforeListening = {
                            recorder.cancel()
                            voice.stop()
                        },
                        assist = {
                            stopDictation()
                            focus.clearFocus()
                            assistFailure = null
                            assisting = true
                        },
                        end = ::end,
                    )
                }
            }
        }
    }

    if (assisting) {
        SceneWalkAssistSheet(
            model = model,
            ui = ui,
            answerable = answerable,
            scope = scope,
            onDismiss = { assisting = false },
            onLateFailure = { assistFailure = it },
        )
    }
    if (readingLog) {
        SceneWalkLogSheet(messages = log, partner = nameTag, onDismiss = { readingLog = false })
    }
    if (confirmingClose) {
        TujiPrompt(
            title = stringResource(R.string.scene_walk_close_title),
            message = stringResource(R.string.scene_walk_close_message),
            confirm = stringResource(R.string.scene_walk_end),
            cancel = stringResource(R.string.chat_cancel),
            onConfirm = {
                confirmingClose = false
                end()
            },
            onCancel = { confirmingClose = false },
            // Not ended: the walk is there to carry on next time (spec §5.8).
            alternative = stringResource(R.string.scene_walk_leave),
            onAlternative = {
                confirmingClose = false
                onClose()
            },
        )
    }
}

/**
 * Moira's voice in a walk: the app's speaker, telling the screen while she is
 * talking, so her closed line reads 「正在說…」 rather than 「再聽一次」.
 */
class MoiraVoice(private val speaker: WordSpeaking) : WordSpeaking by speaker {
    private val saying = MutableStateFlow(0)

    /** How many lines are being said now: above 0 while she talks. */
    val talking: StateFlow<Int> = saying.asStateFlow()

    override suspend fun speak(text: String, language: TargetLanguage, accent: String) =
        watched { speaker.speak(text, language, accent) }

    override suspend fun speak(text: String, language: TargetLanguage, accent: String, rate: Float) =
        watched { speaker.speak(text, language, accent, rate) }

    private suspend fun watched(say: suspend () -> Unit) {
        saying.update { it + 1 }
        try {
            say()
        } finally {
            saying.update { it - 1 }
        }
    }
}

/** What the screen shows for a walk's state, apart from the drawing. Pure, so it is tested. */
internal object SceneWalkLook {

    /** The 場面 the walk is on: the one it was opened with, or a saved walk's. */
    fun sceneId(open: SceneWalkOpen, walkSceneId: String?): SceneId? =
        ((open as? SceneWalkOpen.Scene)?.sceneId ?: walkSceneId)?.let(::SceneId)

    /** The 場面 the walk happens in, once all of it is on the phone. Until then the walk is drawn without it. */
    fun scene(open: SceneWalkOpen, walkSceneId: String?, catalog: SceneCatalog): PracticeScene? {
        val id = sceneId(open, walkSceneId) ?: return null
        return catalog.scene(id)?.takeIf { it.media.isReady }
    }

    /**
     * The photo of the route's first 問句. Before the walk says which route,
     * the one first practice takes.
     */
    fun background(scene: PracticeScene?, routeId: String?): String {
        val stage = scene?.stage ?: return ""
        val question = (stage.route(routeId) ?: stage.defaultRoute)?.questions?.firstOrNull() ?: return ""
        return scene.stageStep(question)?.background.orEmpty()
    }

    /**
     * Saying goodbye once it is over, thinking while she writes. Greeting and
     * listening are the same wave until a listening pose is drawn (Ruling A11).
     */
    fun pose(ui: Ui): MascotPose = when {
        ui.isEnded -> MascotPose.Cheer
        ui.state == null || ui.isWriting || ui.work == Work.Opening || ui.work == Work.Starting -> MascotPose.Think
        else -> MascotPose.Wave
    }

    /** Her opening is being written — not a walk that already has one being read. */
    fun openingInProgress(ui: Ui): Boolean =
        ui.work == Work.Opening || ui.work == Work.Starting || ui.state?.pending?.kind == "opening"

    /**
     * Out of points with the walk still open: the answer or the opening that
     * could not be paid for. Nothing else goes out; the walk stays, to end.
     */
    fun outOfPoints(ui: Ui): Boolean {
        val outgoing = (ui.outgoing?.status as? Outgoing.Status.Failed)?.failure == Failure.InsufficientPoints
        val opening = ui.state?.needsOpening == true && ui.actionFailure == Failure.InsufficientPoints
        return outgoing || opening
    }

    /** The three 回應, 請再說一次, the field and 幫我接話. */
    fun answerable(ui: Ui): Boolean = ui.canAnswer && !outOfPoints(ui)

    /**
     * 履歷. The line being answered stays out while 字幕 is closed: reading it
     * there would be 字幕 the answer never said it used.
     */
    fun log(ui: Ui): List<SceneWalkMessage> {
        val messages = ui.state?.messages.orEmpty()
        val latest = ui.latestTurn?.id
        if (ui.subtitlesShown || ui.isEnded || latest == null) return messages
        return messages.filter { it.id != latest }
    }

    /** Why the walk, its opening or its end did not happen. */
    @StringRes
    fun failureSentence(failure: Failure): Int = when (failure) {
        Failure.Offline -> R.string.scene_walk_failure_offline
        Failure.InsufficientPoints -> R.string.scene_walk_out_of_points
        Failure.SceneUnavailable -> R.string.scene_walk_failure_scene
        // Only 幫我表達 meets it: this line's two are spent, and come back after the next answer.
        Failure.AssistLimit -> R.string.scene_walk_assist_limit
        Failure.RateLimited, Failure.Busy, Failure.SignedOut, Failure.Unavailable, Failure.Outdated,
        Failure.Ended, Failure.Failed, Failure.Undelivered,
        -> R.string.scene_walk_failure_unavailable
    }

    /**
     * Why an answer did not get there. It is still there to send again under
     * the same request id. None says nothing was charged: an undelivered one
     * may have landed in a race, and a failed one may have landed and been
     * charged before its response broke. A failed one says only what the
     * resend keeps: it is never charged twice.
     */
    @StringRes
    fun answerSentence(failure: Failure): Int = when (failure) {
        Failure.Offline -> R.string.scene_walk_answer_offline
        Failure.Undelivered -> R.string.scene_walk_undelivered
        Failure.InsufficientPoints, Failure.SceneUnavailable -> failureSentence(failure)
        Failure.RateLimited, Failure.Busy, Failure.SignedOut, Failure.Unavailable, Failure.Outdated,
        Failure.AssistLimit, Failure.Ended, Failure.Failed,
        -> R.string.scene_walk_answer_failed
    }

    /** Whether loading the walk again may work. Out of points or out of reach, it will not. */
    fun retryable(failure: Failure): Boolean =
        failure != Failure.InsufficientPoints && failure != Failure.SceneUnavailable
}

// MARK: - 標題列

/** ✕, the 場面, what this walk has taken, 履歷. Drawn here so a long title gives way to them. */
@Composable
private fun WalkBar(title: String, spent: Int?, logEnabled: Boolean, onClose: () -> Unit, onLog: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = TujiSpace.S4),
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val closeLabel = stringResource(R.string.form_close)
            // On the page margin, as TujiNavBar's: the 48dp target reaches back into the gutter.
            Box(
                Modifier
                    .offset(x = -TujiSpace.S3)
                    .size(48.dp)
                    .tujiClickable(onClick = onClose)
                    .semantics { contentDescription = closeLabel; role = Role.Button },
                contentAlignment = Alignment.Center,
            ) { TujiGlyph.Close(tint = TujiColor.Ink) }
            Text(
                title,
                style = TujiType.h3,
                color = TujiColor.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            spent?.let {
                Text(
                    stringResource(R.string.scene_walk_spent, it),
                    style = TujiType.label.copy(fontFeatureSettings = "tnum"),
                    color = TujiColor.Ink2,
                    maxLines = 1,
                )
            }
            // 36dp to look at, 44dp to tap.
            Box(
                Modifier
                    .heightIn(min = 44.dp)
                    .tujiClickable(enabled = logEnabled, onClick = onLog)
                    .semantics { role = Role.Button }
                    .testTag("sceneWalk.log"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .alpha(if (logEnabled) 1f else 0.4f)
                        .height(36.dp)
                        .border(TujiBorder.Bw1, TujiColor.Ink)
                        .padding(horizontal = TujiSpace.S3),
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(R.string.scene_walk_log), style = TujiType.bodySmStrong, color = TujiColor.Ink, maxLines = 1) }
            }
        }
        Box(Modifier.fillMaxWidth().height(TujiBorder.Bw1).background(TujiColor.Rule))
    }
}

// MARK: - 狀態

@Composable
private fun FailedState(failure: Failure, modifier: Modifier, onRetry: () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(TujiSpace.S5),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TujiSpace.S3, Alignment.CenterVertically),
    ) {
        MascotFigure(MascotPose.Sleep, 96.dp)
        Text(stringResource(SceneWalkLook.failureSentence(failure)), style = TujiType.body, color = TujiColor.Ink2, textAlign = TextAlign.Center)
        if (SceneWalkLook.retryable(failure)) {
            TujiButton(text = stringResource(R.string.chat_try_again), onClick = onRetry)
        }
    }
}

// MARK: - 舞台

/** While typing: her name and line, without the stage. */
@Composable
private fun CompactLine(nameTag: String, line: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(TujiColor.Paper2).padding(TujiSpace.S3),
        verticalArrangement = Arrangement.spacedBy(TujiSpace.S1),
    ) {
        Text(nameTag, style = TujiType.label, color = TujiColor.Ink3)
        line()
    }
}

/**
 * Her line: closed, a way to hear it again; with 字幕, the words, their reading
 * and meaning, and 跟讀. Before her first line, what is happening: her opening
 * being written, or the walk being read.
 */
@Composable
private fun WalkLine(
    ui: Ui,
    talking: Boolean,
    shadowing: ShadowingRecorder.State,
    lineIndex: Int,
    onReplay: () -> Unit,
    onShadow: (ChatTargetText) -> Unit,
) {
    val turn = ui.latestTurn?.ai
    when {
        turn != null && ui.subtitlesShown -> Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TujiSpace.S1)) {
                ChatSentence(turn.line, showTranslation = true, showReading = true)
                if (shadowing.line == lineIndex) ShadowingFeedback(shadowing.phase)
            }
            ShadowingButton(active = shadowing.isActive(lineIndex)) { onShadow(turn.line) }
        }
        turn != null -> {
            val label = stringResource(R.string.scene_walk_listen_again)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .tujiClickable(onClick = onReplay)
                    .semantics(mergeDescendants = true) { contentDescription = label; role = Role.Button },
                horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TujiGlyph.Speaker(size = 18.dp)
                Text(
                    stringResource(if (talking) R.string.scene_walk_speaking else R.string.scene_walk_listen_again),
                    style = TujiType.bodyStrong,
                    color = TujiColor.Ink,
                )
            }
        }
        SceneWalkLook.openingInProgress(ui) -> Row(
            Modifier.heightIn(min = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TujiIndeterminateBar(Modifier.width(40.dp))
            Text(stringResource(R.string.scene_walk_opening), style = TujiType.bodySm, color = TujiColor.Ink3)
        }
        // The walk is being read: whether it has an opening is not known yet.
        ui.state == null -> Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
            TujiIndeterminateBar(Modifier.width(40.dp))
        }
        // Her opening did not come: the notice under the replies says so and offers it again.
        else -> Spacer(Modifier.height(44.dp))
    }
}

// MARK: - 回答區

@Composable
private fun Answers(
    ui: Ui,
    answerable: Boolean,
    modifier: Modifier,
    onReplay: () -> Unit,
    onAgain: () -> Unit,
    onSlow: () -> Unit,
    onSubtitles: () -> Unit,
    onFillExample: (String) -> Unit,
    onChoose: (ChatOption) -> Unit,
) {
    val turn = ui.latestTurn?.ai
    val hasAnswered = (ui.state?.walk?.answers ?: 0) > 0 || ui.outgoing != null
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = TujiSpace.S4, vertical = TujiSpace.S2),
        verticalArrangement = Arrangement.spacedBy(TujiSpace.S3),
    ) {
        val intent = ui.state?.intent.orEmpty()
        if (!hasAnswered && intent.isNotEmpty()) {
            Text(stringResource(R.string.scene_walk_intent, intent), style = TujiType.bodySmStrong, color = TujiColor.Ink2)
        }
        // 重播、慢速、字幕 are free and local; only 請再說一次 is an answer, and costs like one.
        // They wrap rather than scroll: 字幕 must not sit off-screen in a longer language.
        val hasLine = turn != null
        FlowRow(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
            WalkPill(stringResource(R.string.scene_walk_replay), enabled = hasLine, onClick = onReplay)
            WalkPill(stringResource(R.string.scene_say_again), enabled = answerable, onClick = onAgain)
            WalkPill(stringResource(R.string.scene_slow), enabled = hasLine, onClick = onSlow)
            WalkPill(
                stringResource(R.string.scene_subtitles),
                enabled = hasLine,
                pressed = ui.subtitlesShown,
                onClick = onSubtitles,
                modifier = Modifier.testTag("sceneWalk.subtitles"),
            )
        }
        val example = turn?.example
        if (ui.exampleShown && example != null) ExampleCard(example, answerable) { onFillExample(example.text) }
        val options = turn?.options.orEmpty()
        if (options.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                Text(stringResource(R.string.scene_what_say), style = TujiType.h3, color = TujiColor.Ink)
                options.forEach { option -> OptionButton(option, answerable) { onChoose(option) } }
            }
        }
    }
}

/** A capsule, 36dp to look at and 44dp to tap. */
@Composable
private fun WalkPill(title: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, pressed: Boolean = false) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .tujiClickable(enabled = enabled, onClick = onClick)
            .semantics { role = Role.Button; selected = pressed },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(36.dp)
                .background(if (pressed) TujiColor.Ink else TujiColor.Paper2, CircleShape)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                title,
                style = TujiType.label,
                maxLines = 1,
                color = when {
                    pressed -> TujiColor.Paper
                    enabled -> TujiColor.Ink2
                    else -> TujiColor.Ink3
                },
            )
        }
    }
}

/** A 回應, sent as it is; its translation always shows. */
@Composable
private fun OptionButton(option: ChatOption, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .background(TujiColor.Paper2)
            .tujiClickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .testTag("sceneWalk.option")
            .padding(horizontal = TujiSpace.S3, vertical = TujiSpace.S2),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(option.answer.text, style = TujiType.bodyStrong, color = TujiColor.Ink)
        option.answer.translation?.let { Text(it, style = TujiType.bodySm, color = TujiColor.Ink2) }
    }
}

/** 示範回答, opened from 幫我接話: under the supports, where the 回應 are. */
@Composable
private fun ExampleCard(example: ChatTargetText, enabled: Boolean, onFill: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(TujiBorder.Bw2).fillMaxHeight().background(TujiColor.BrandSecondary))
        Column(Modifier.padding(TujiSpace.S3), verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
            Text(stringResource(R.string.chat_example), style = TujiType.label, color = TujiColor.Ink3)
            ChatSentence(example, showTranslation = true, showReading = true)
            Text(
                stringResource(R.string.scene_walk_example_fill),
                style = TujiType.bodySmStrong,
                color = if (enabled) TujiColor.Ink else TujiColor.Ink3,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .tujiClickable(enabled = enabled, onClick = onFill)
                    .semantics { role = Role.Button }
                    .padding(vertical = TujiSpace.S3),
            )
        }
    }
}
