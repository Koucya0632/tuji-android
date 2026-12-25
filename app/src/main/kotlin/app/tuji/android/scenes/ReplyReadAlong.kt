package app.tuji.android.scenes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.tuji.android.R
import app.tuji.android.assistant.ShadowingButton
import app.tuji.android.assistant.ShadowingFeedback
import app.tuji.android.assistant.ShadowingRecorder
import app.tuji.android.assistant.rememberMicrophone
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.model.FuriganaSegment
import app.tuji.android.core.scenes.GlossToken
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.StageReply

/**
 * 跟讀 on the reply just given, for whoever wants to say it out loud before
 * they have to. The practice session never hears of it.
 */
@Composable
internal fun ReplyReadAlong(
    scenes: Scenes,
    scene: PracticeScene,
    reply: StageReply,
    /** Whatever the screen was playing is about to be cut off. */
    onTakeOver: () -> Unit,
    onPick: (GlossToken) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { ShadowingRecorder(context, scope) }
    val shadowing by recorder.state.collectAsState()
    val microphone = rememberMicrophone(refused = { recorder.denied(LINE) })
    val plays by scenes.plays.collectAsState()
    LaunchedEffect(plays) { recorder.interrupt() }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { recorder.interrupt() }

    Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.scene_you_said), style = TujiType.label, color = TujiColor.Ink3)
            GlossedLine(reply.text, scene.gloss(reply.text), TujiType.bodyStrong, onPick)
            ShadowingFeedback(shadowing.phase, R.string.scene_phone_caught)
        }
        ScenePlayButton("${stringResource(R.string.scene_you_said)}, ${stringResource(R.string.scene_replay)}", {
            onTakeOver()
            scenes.say(reply, scene)
        }, filled = false)
        val listening = shadowing.isActive(LINE)
        ShadowingButton(listening, size = 44.dp) {
            if (listening) {
                recorder.stop()
            } else {
                onTakeOver()
                scenes.stop()
                microphone { recorder.start(reply, scene) }
            }
        }
    }
}

/** The recorder tells lines apart by number; there is only the one here. */
private const val LINE = 0

internal fun ShadowingRecorder.start(reply: StageReply, scene: PracticeScene) =
    start(LINE, reply.text, scene.destination.language, scene.gloss(reply.text)?.map { FuriganaSegment(it.t, it.r) })
