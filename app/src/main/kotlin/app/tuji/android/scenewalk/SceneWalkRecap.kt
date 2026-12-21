package app.tuji.android.scenewalk

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import app.tuji.android.R
import app.tuji.android.core.design.TujiBorder
import app.tuji.android.core.design.TujiButton
import app.tuji.android.core.design.TujiButtonStyle
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.model.SceneWalkRecap
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.scenewalk.SceneWalkModel.Failure
import kotlinx.coroutines.launch

// 場面走一遍 — the recap when a walk ends: which 問句 came up and whether each
// was understood the first time, then 再走一遍 or 回場面. iOS's
// `SceneWalkRecapView`.
//
// The server's recap says what happened. The 場面 gives each 問句 its words.
// A 問句 the app does not know (the server is newer) is left out.

/** One 聽的 問句 in the recap. */
sealed interface SceneWalkRecapRow {
    data class Understood(val q: SceneQuestion) : SceneWalkRecapRow
    data class Missed(val q: SceneQuestion) : SceneWalkRecapRow
    data class NotAsked(val q: SceneQuestion) : SceneWalkRecapRow
}

/**
 * The recap in the server's order. 「要看畫面的」 questions only say whether
 * they came up. A question is listed under the kind the 場面 gives it.
 */
fun recapRows(
    recap: SceneWalkRecap,
    scene: PracticeScene,
): Pair<List<SceneWalkRecapRow>, List<Pair<SceneQuestion, Boolean>>> {
    val known = scene.questions.associateBy { it.id.raw }
    val listening = recap.listening.mapNotNull { entry ->
        val question = known[entry.questionId]?.takeIf { it.kind == SceneQuestion.Kind.Listening } ?: return@mapNotNull null
        when {
            !entry.asked -> SceneWalkRecapRow.NotAsked(question)
            entry.understood -> SceneWalkRecapRow.Understood(question)
            else -> SceneWalkRecapRow.Missed(question)
        }
    }
    val screen = recap.screen.mapNotNull { entry ->
        val question = known[entry.questionId]?.takeIf { it.kind == SceneQuestion.Kind.Screen } ?: return@mapNotNull null
        question to entry.asked
    }
    return listening to screen
}

/** Server recap status does not prove this device resolved the protected question. */
internal fun recapGoal(question: SceneQuestion, language: UiLanguage): String? =
    if (question.hasProtectedPreview) null else question.goal.resolved(language)

private const val TAG = "SceneWalkRecap"

/**
 * The end of a walk. Settles a walk that only ended on Moira's goodbye (the
 * server still says active): ends it once, free, and shows the recap either
 * way. [onBack] is 回場面: the page pops, to the 場面頁 or the history it came from.
 */
@Composable
internal fun SceneWalkRecapPage(
    model: SceneWalkModel,
    ui: SceneWalkModel.Ui,
    scene: PracticeScene?,
    language: UiLanguage,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var triedAgain by remember { mutableStateOf(false) }
    val state = ui.state
    val lines = if (scene != null && state != null) recapRows(state.recap, scene) else null

    LaunchedEffect(state?.walk?.id) {
        if (model.ui.value.state?.walk?.isActive != true) return@LaunchedEffect
        model.end()
        val after = model.ui.value
        // Not settled: the recap still shows, and this is the only trace of why.
        // No failure means this end did not run (another was on its way, or
        // 再走一遍 moved on): nothing to log.
        val failure = after.actionFailure
        if (after.state?.walk?.isActive == true && failure != null) {
            Log.w(TAG, "could not settle the walk after Moira's goodbye: $failure")
            model.clearActionFailure()
        }
    }

    SceneWalkRecapContent(
        listening = lines?.first.orEmpty(),
        screen = lines?.second.orEmpty(),
        language = language,
        busy = ui.work != null,
        failure = if (triedAgain) ui.actionFailure else null,
        // Without points for a reply, only 回場面: nothing to buy here.
        onAgain = if (state != null && SceneWalkOffer.coversAReply(state.offer)) {
            {
                triedAgain = true
                scope.launch { model.walkAgain() }
            }
        } else {
            null
        },
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
internal fun SceneWalkRecapContent(
    listening: List<SceneWalkRecapRow>,
    screen: List<Pair<SceneQuestion, Boolean>>,
    language: UiLanguage,
    busy: Boolean,
    failure: Failure?,
    onAgain: (() -> Unit)?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().testTag("sceneWalk.recap")) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(TujiSpace.S3),
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S3),
        ) {
            Text(stringResource(R.string.scene_walk_ended), style = TujiType.bodyStrong, color = TujiColor.Ink)
            if (listening.isNotEmpty()) {
                Column {
                    Heading(R.string.scene_walk_recap_listening)
                    listening.forEach { row ->
                        when (row) {
                            is SceneWalkRecapRow.Understood ->
                                RecapRow(recapGoal(row.q, language) ?: stringResource(R.string.scene_walk_recap_protected_question), stringResource(R.string.scene_walk_recap_understood), asked = true)
                            is SceneWalkRecapRow.Missed ->
                                RecapRow(recapGoal(row.q, language) ?: stringResource(R.string.scene_walk_recap_protected_question), stringResource(R.string.scene_walk_recap_missed), asked = true, emphasis = true)
                            is SceneWalkRecapRow.NotAsked ->
                                RecapRow(recapGoal(row.q, language) ?: stringResource(R.string.scene_walk_recap_protected_question), stringResource(R.string.scene_walk_recap_not_asked), asked = false)
                        }
                    }
                }
            }
            if (screen.isNotEmpty()) {
                Column {
                    Heading(R.string.scene_walk_recap_screen)
                    screen.forEach { (question, asked) ->
                        RecapRow(
                            recapGoal(question, language) ?: stringResource(R.string.scene_walk_recap_protected_question),
                            if (asked) null else stringResource(R.string.scene_walk_recap_not_asked),
                            asked = asked,
                        )
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(TujiColor.Paper)) {
            Box(Modifier.fillMaxWidth().height(TujiBorder.Bw1).background(TujiColor.Rule))
            Column(Modifier.padding(TujiSpace.S3), verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                failure?.let {
                    Text(
                        stringResource(SceneWalkLook.failureSentence(it)),
                        style = TujiType.bodySm,
                        color = TujiColor.Ink2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3)) {
                    TujiButton(
                        text = stringResource(R.string.scene_walk_recap_back),
                        onClick = onBack,
                        style = TujiButtonStyle.Secondary,
                        enabled = !busy,
                        modifier = Modifier.weight(1f).testTag("sceneWalk.recapBack"),
                    )
                    if (onAgain != null) {
                        TujiButton(
                            text = stringResource(R.string.scene_walk_recap_again),
                            onClick = onAgain,
                            enabled = !busy,
                            modifier = Modifier.weight(1f).testTag("sceneWalk.recapAgain"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: Int) {
    Text(stringResource(text), style = TujiType.label, color = TujiColor.Ink3, modifier = Modifier.padding(bottom = TujiSpace.S1))
}

@Composable
private fun RecapRow(goal: String, label: String?, asked: Boolean, emphasis: Boolean = false) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = TujiSpace.S3),
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3),
        ) {
            Text(goal, style = TujiType.body, color = if (asked) TujiColor.Ink else TujiColor.Ink3, modifier = Modifier.weight(1f).alignByBaseline())
            if (label != null) {
                Text(
                    label,
                    style = TujiType.label,
                    color = if (emphasis) TujiColor.Ink else TujiColor.Ink3,
                    fontWeight = if (emphasis) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(TujiBorder.Bw1).background(TujiColor.Rule))
    }
}
