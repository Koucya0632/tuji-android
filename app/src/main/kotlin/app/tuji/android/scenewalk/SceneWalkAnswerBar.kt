package app.tuji.android.scenewalk

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tuji.android.R
import app.tuji.android.assistant.Dictation
import app.tuji.android.assistant.SpeechSession
import app.tuji.android.assistant.UserTurnRow
import app.tuji.android.assistant.openAppSettings
import app.tuji.android.assistant.rememberMicrophone
import app.tuji.android.core.design.TujiBorder
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiIndeterminateBar
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.rememberTujiHaptics
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.scenewalk.SceneWalkModel.Failure
import app.tuji.android.scenewalk.SceneWalkModel.Outgoing
import app.tuji.android.scenewalk.SceneWalkModel.Ui
import app.tuji.android.scenewalk.SceneWalkModel.Work
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 走一遍's answer bar, under the replies — iOS's `SceneWalkAnswerBar`. What
 * became of the last answer, 語音輸入's state, and the field: 語音輸入 inside
 * it, with 送出 beside the mic once it holds an answer (the mic stays, so more
 * can be said after what is typed), and 幫我接話 or 停止 next to it.
 *
 * Every action is the model's; [end] and [assist] are the screen's, which also
 * owns [dictation] so the rest of the screen can silence it.
 */
@Composable
internal fun SceneWalkAnswerBar(
    model: SceneWalkModel,
    ui: Ui,
    /** [SceneWalkLook.answerable]: false while writing and when out of points. */
    answerable: Boolean,
    dictation: Dictation,
    language: TargetLanguage,
    /** Why the last 結束 did not go through. */
    endFailure: Failure?,
    /** Why a 幫我表達 did not come back after its sheet had closed. */
    assistFailure: Failure?,
    scope: CoroutineScope,
    onFieldFocus: (Boolean) -> Unit,
    /** Before the mic opens: Moira and 跟讀 go quiet. */
    beforeListening: () -> Unit,
    assist: () -> Unit,
    end: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val phase by dictation.phase.collectAsStateWithLifecycle()
    val listening = phase == Dictation.Phase.Listening
    val microphone = rememberMicrophone(refused = dictation::denied)

    fun stopDictation() {
        dictation.cancel()
        model.endDictation()
    }

    // Listens in the 場面's language and writes what is heard after what the
    // field already holds. Starting again replaces the try.
    fun startDictation() {
        focus.clearFocus()
        beforeListening()
        microphone {
            model.beginDictation()
            dictation.start(SpeechSession.locale(language)) { heard -> model.dictated(heard) }
        }
    }

    Column {
        Box(Modifier.fillMaxWidth().height(TujiBorder.Bw1).background(TujiColor.Rule))
        Column(
            Modifier.padding(horizontal = TujiSpace.S4, vertical = TujiSpace.S2),
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        ) {
            Notices(
                ui = ui,
                endFailure = endFailure,
                assistFailure = assistFailure,
                retry = model::retryOutgoing,
                retryOpening = { scope.launch { model.retryOpening() } },
                end = end,
            )
            if (phase != Dictation.Phase.Idle) {
                DictationBar(phase, language, onDone = dictation::stop, onDismiss = ::stopDictation)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2), verticalAlignment = Alignment.Bottom) {
                Row(
                    Modifier
                        .weight(1f)
                        .alpha(if (answerable) 1f else 0.5f)
                        .background(TujiColor.Paper2)
                        .then(if (listening) Modifier.border(TujiBorder.Bw2, TujiColor.Current) else Modifier),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    WalkField(
                        value = ui.draft,
                        onValueChange = {
                            // Typing takes the draft over from the mic.
                            if (listening) stopDictation()
                            model.setDraft(it)
                        },
                        placeholder = stringResource(R.string.scene_walk_placeholder),
                        enabled = answerable,
                        onFocus = onFieldFocus,
                        modifier = Modifier.weight(1f).testTag("sceneWalk.field"),
                    )
                    MicButton(listening, enabled = answerable) { if (listening) dictation.stop() else startDictation() }
                    if (ui.draft.isNotBlank()) {
                        SendButton(enabled = answerable && ui.canSend) {
                            stopDictation()
                            focus.clearFocus()
                            model.send()
                        }
                    }
                }
                if (ui.outgoing?.status == Outgoing.Status.Sending) {
                    CornerButton(stringResource(R.string.chat_stop), ink = true, enabled = true, tag = "sceneWalk.stop", onClick = {
                        scope.launch { model.stop() }
                    }) { TujiGlyph.StopSquare(size = 12.dp, tint = TujiColor.Paper) }
                } else {
                    CornerButton(stringResource(R.string.chat_supports), ink = false, enabled = answerable, tag = "sceneWalk.assist", onClick = assist) {
                        TujiGlyph.Sparkles(size = 18.dp, tint = if (answerable) TujiColor.Ink else TujiColor.Ink3)
                    }
                }
            }
        }
    }
}

// MARK: - 送出後

/**
 * The answer on its way or the one that did not get there, an opening that did
 * not arrive, a 結束 or 幫我表達 that did not go through, and a 結束 that is
 * going through.
 */
@Composable
private fun Notices(
    ui: Ui,
    endFailure: Failure?,
    assistFailure: Failure?,
    retry: () -> Unit,
    retryOpening: () -> Unit,
    end: () -> Unit,
) {
    val tryAgain = stringResource(R.string.chat_try_again)
    // Out of points: the walk stays, to end it and read the recap. Nothing to buy here.
    val endAndRecap = stringResource(R.string.scene_walk_end_recap)
    ui.outgoing?.let { outgoing ->
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(TujiSpace.S1)) {
            UserTurnRow(outgoing.text, Modifier.alpha(if (outgoing.status == Outgoing.Status.Sending) 0.6f else 1f))
            when (val status = outgoing.status) {
                Outgoing.Status.Sending -> Unit
                Outgoing.Status.Stopped -> Notice(stringResource(R.string.scene_walk_stopped)) { NoticeAction(tryAgain, retry) }
                is Outgoing.Status.Failed -> if (status.failure == Failure.InsufficientPoints) {
                    Notice(stringResource(R.string.scene_walk_out_of_points)) { NoticeAction(endAndRecap, end) }
                } else {
                    Notice(stringResource(SceneWalkLook.answerSentence(status.failure))) { NoticeAction(tryAgain, retry) }
                }
            }
        }
    }
    if (ui.state?.needsOpening == true && !ui.isWriting && ui.work == null) {
        val failure = ui.actionFailure
        Notice(stringResource(failure?.let(SceneWalkLook::failureSentence) ?: R.string.scene_walk_opening_missing)) {
            if (failure == Failure.InsufficientPoints) NoticeAction(endAndRecap, end) else NoticeAction(tryAgain, retryOpening)
        }
    }
    // Its button ends: trying a 結束 again must end, never send anything.
    if (endFailure != null && ui.work == null) {
        Notice(stringResource(SceneWalkLook.failureSentence(endFailure))) { NoticeAction(stringResource(R.string.scene_walk_end), end) }
    }
    // Its sheet had closed; 幫我接話 is there to try again.
    if (assistFailure != null && ui.work == null) {
        Notice(stringResource(SceneWalkLook.failureSentence(assistFailure))) {}
    }
    if (ui.work == Work.Ending) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).background(TujiColor.Paper2).padding(horizontal = TujiSpace.S3),
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TujiIndeterminateBar(Modifier.width(40.dp))
            Text(stringResource(R.string.scene_walk_ending), style = TujiType.bodySm, color = TujiColor.Ink2)
        }
    }
}

@Composable
private fun Notice(text: String, actions: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(TujiColor.Paper2).padding(horizontal = TujiSpace.S3),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = TujiType.bodySm, color = TujiColor.Ink2, modifier = Modifier.weight(1f).padding(vertical = TujiSpace.S2))
        actions()
    }
}

@Composable
private fun NoticeAction(title: String, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .tujiClickable(onClick = onClick)
            .semantics { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Text(title, style = TujiType.bodySmStrong, color = TujiColor.Ink) }
}

// MARK: - 輸入

/** The answer field: 紙2 ground, 瞳黃 around it while typing. Up to three lines. */
@Composable
internal fun WalkField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = TujiType.body,
    onFocus: (Boolean) -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) { onFocus(focused) }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        minLines = 1,
        maxLines = 3,
        textStyle = style.copy(color = TujiColor.Ink),
        cursorBrush = SolidColor(TujiColor.Ink),
        interactionSource = interaction,
        modifier = modifier
            .heightIn(min = 52.dp)
            .background(TujiColor.Paper2)
            .then(if (focused) Modifier.border(TujiBorder.Bw2, TujiColor.Current) else Modifier),
        decorationBox = { inner ->
            Box(Modifier.padding(TujiSpace.S3), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, style = style, color = TujiColor.Ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        },
    )
}

@Composable
private fun MicButton(listening: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val haptics = rememberTujiHaptics()
    val label = stringResource(if (listening) R.string.dictation_stop else R.string.dictation_start)
    Box(
        Modifier
            .size(width = 44.dp, height = 52.dp)
            .background(if (listening) TujiColor.Current else TujiColor.Paper2)
            .tujiClickable(enabled = enabled) {
                haptics.soft()
                onClick()
            }
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        if (listening) TujiGlyph.StopSquare(size = 14.dp) else TujiGlyph.Mic(size = 17.dp)
    }
}

@Composable
private fun SendButton(enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.chat_send)
    Box(
        Modifier
            .size(width = 44.dp, height = 52.dp)
            .background(if (enabled) TujiColor.Ink else TujiColor.Paper3)
            .tujiClickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label; role = Role.Button }
            .testTag("sceneWalk.send"),
        contentAlignment = Alignment.Center,
    ) { TujiGlyph.ArrowUp(size = 17.dp, tint = if (enabled) TujiColor.Paper else TujiColor.Ink3) }
}

/** The bottom right: 幫我接話, or 停止 while an answer is on its way. */
@Composable
private fun CornerButton(
    title: String,
    ink: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Row(
        Modifier
            .heightIn(min = 52.dp)
            .background(if (ink) TujiColor.Ink else TujiColor.Paper2)
            .tujiClickable(enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .testTag(tag)
            .padding(horizontal = TujiSpace.S3),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Text(
            title,
            style = TujiType.bodySmStrong,
            maxLines = 1,
            color = when {
                ink -> TujiColor.Paper
                enabled -> TujiColor.Ink
                else -> TujiColor.Ink3
            },
        )
    }
}

// MARK: - 語音輸入

/** 語音輸入's line above the field: what it is listening for, or why it cannot. */
@Composable
private fun DictationBar(phase: Dictation.Phase, language: TargetLanguage, onDone: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val note = when (phase) {
            Dictation.Phase.Listening -> stringResource(
                if (language == TargetLanguage.JA) R.string.dictation_listening_japanese else R.string.dictation_listening_english,
            )
            Dictation.Phase.Denied -> stringResource(R.string.dictation_denied)
            Dictation.Phase.Unavailable -> stringResource(R.string.speech_unavailable)
            Dictation.Phase.Offline -> stringResource(R.string.speech_offline)
            Dictation.Phase.Failed -> stringResource(R.string.speech_failed)
            Dictation.Phase.Idle -> ""
        }
        Text(note, style = TujiType.bodySm, color = TujiColor.Ink2, maxLines = 2, modifier = Modifier.weight(1f))
        when (phase) {
            Dictation.Phase.Idle -> Unit
            Dictation.Phase.Listening -> NoticeAction(stringResource(R.string.dictation_done), onDone)
            else -> {
                if (phase == Dictation.Phase.Denied) NoticeAction(stringResource(R.string.speech_open_settings)) { openAppSettings(context) }
                val close = stringResource(R.string.dictation_dismiss)
                Box(
                    Modifier
                        .size(44.dp)
                        .tujiClickable(onClick = onDismiss)
                        .semantics { contentDescription = close; role = Role.Button },
                    contentAlignment = Alignment.Center,
                ) { TujiGlyph.Close(size = 13.dp) }
            }
        }
    }
}
