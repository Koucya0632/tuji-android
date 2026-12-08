package app.tuji.android.scenewalk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.tuji.android.R
import app.tuji.android.assistant.ChatSentence
import app.tuji.android.core.design.TujiBorder
import app.tuji.android.core.design.TujiButton
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiIndeterminateBar
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.SceneWalkMessage
import app.tuji.android.form.TujiSheet
import app.tuji.android.scenewalk.SceneWalkModel.Failure
import app.tuji.android.scenewalk.SceneWalkModel.Ui
import app.tuji.android.scenewalk.SceneWalkModel.Work
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

// 場面走一遍 — what opens over the walk: 幫我接話 and 履歷. iOS's `SceneWalkSheets`.

/**
 * 幫我接話 — 幫我表達 (what the person wants to say, typed in Chinese, comes
 * back in Japanese in the field, not sent) and 看示範回答. 換個問題 and
 * 簡單一點 are not here: what the other person asks is the 場面's.
 *
 * [scope] is the screen's: closing the sheet does not drop a 幫我表達 on its way.
 * One that comes back after the sheet closed neither closes a sheet opened
 * since nor loses its failure: that goes to [onLateFailure], for the screen.
 */
@Composable
internal fun SceneWalkAssistSheet(
    model: SceneWalkModel,
    ui: Ui,
    answerable: Boolean,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    onLateFailure: (Failure) -> Unit,
) {
    val focus = LocalFocusManager.current
    var idea by rememberSaveable { mutableStateOf("") }
    /** Why the last 幫我表達 did not come back. */
    var failure by remember { mutableStateOf<Failure?>(null) }
    /** This sheet is still the one open: false once it has closed, whatever opens next. */
    val open = remember { AtomicBoolean(true) }
    DisposableEffect(Unit) { onDispose { open.set(false) } }
    val writing = ui.work == Work.Express
    val assistsLeft = ui.state?.assistsLeft ?: 0
    val canExpress = idea.isNotBlank() && answerable && ui.canExpress && !writing
    val example = ui.latestTurn?.ai?.example

    // What comes back fills the field; the sheet gets out of the way of it.
    fun submit() {
        focus.clearFocus()
        failure = null
        scope.launch {
            model.express(idea)
            val refused = model.ui.value.actionFailure
            if (refused != null) model.clearActionFailure()
            when {
                !open.get() -> refused?.let(onLateFailure)
                refused != null -> failure = refused
                else -> onDismiss()
            }
        }
    }

    TujiSheet(
        title = stringResource(R.string.chat_supports),
        onDismiss = onDismiss,
        maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.9f,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(TujiSpace.S4),
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S4),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                Text(stringResource(R.string.scene_walk_express_note), style = TujiType.bodySm, color = TujiColor.Ink2)
                WalkField(
                    value = idea,
                    onValueChange = { idea = it },
                    placeholder = stringResource(R.string.scene_walk_express_placeholder),
                    enabled = !writing,
                    modifier = Modifier.fillMaxWidth(),
                )
                failure?.let { Text(stringResource(SceneWalkLook.failureSentence(it)), style = TujiType.bodySm, color = TujiColor.Ink2) }
                Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.scene_walk_assists_left, assistsLeft),
                        style = TujiType.label.copy(fontFeatureSettings = "tnum"),
                        color = TujiColor.Ink3,
                        modifier = Modifier.weight(1f),
                    )
                    if (writing) TujiIndeterminateBar(Modifier.width(40.dp))
                }
                TujiButton(
                    text = stringResource(R.string.scene_walk_express),
                    onClick = ::submit,
                    enabled = canExpress,
                    modifier = Modifier.testTag("sceneWalk.express"),
                )
            }
            Box(Modifier.fillMaxWidth().height(TujiBorder.Bw1).background(TujiColor.Rule))
            // Opens under the supports, where the 回應 are.
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .alpha(if (example != null) 1f else 0.5f)
                    .background(TujiColor.Paper2)
                    .tujiClickable(enabled = example != null) {
                        model.showExample()
                        onDismiss()
                    }
                    .semantics { role = Role.Button }
                    .padding(horizontal = TujiSpace.S3),
                contentAlignment = Alignment.CenterStart,
            ) { Text(stringResource(R.string.scene_walk_see_example), style = TujiType.bodyStrong, color = TujiColor.Ink) }
        }
    }
}

/**
 * 履歷 — what was said so far: Moira's lines with their reading and meaning,
 * and the person's answers. [messages] is already what may be shown
 * ([SceneWalkLook.log]).
 */
@Composable
internal fun SceneWalkLogSheet(messages: List<SceneWalkMessage>, partner: String, onDismiss: () -> Unit) {
    TujiSheet(
        title = stringResource(R.string.scene_walk_log),
        onDismiss = onDismiss,
        maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.9f,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(TujiSpace.S4),
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S4),
        ) {
            messages.forEach { message ->
                val ai = message.ai
                val user = message.user
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (ai != null) {
                        Text(partner, style = TujiType.label, color = TujiColor.Ink3)
                        ChatSentence(ai.line, showTranslation = true, showReading = true)
                    } else if (user != null) {
                        Text(stringResource(R.string.scene_walk_you), style = TujiType.label, color = TujiColor.Ink3)
                        SelectionContainer { Text(user.text, style = TujiType.bodyStrong, color = TujiColor.Ink) }
                    }
                }
            }
        }
    }
}
