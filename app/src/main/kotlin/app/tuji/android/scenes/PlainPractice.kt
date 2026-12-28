package app.tuji.android.scenes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import app.tuji.android.core.scenes.PracticeMode
import app.tuji.android.core.scenes.PracticeStep
import app.tuji.android.core.scenes.ScenePracticeSession
import app.tuji.android.core.scenes.ScenePracticeSession.Phase
import app.tuji.android.core.scenes.ScenePracticeSession.QuestionPhase
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SpokenLine

/**
 * A 問句 with no staging, asked on paper: what the line means, or the drawn
 * screen, as a list to pick from. Every 場面 the app ships is staged; one that
 * is published need not be.
 */
@Composable
internal fun PlainPractice(
    scenes: Scenes,
    session: ScenePracticeSession,
    phase: Phase.Practising,
    language: UiLanguage,
    related: List<SceneWord>,
    onOpenWord: (String) -> Unit,
    onClose: () -> Unit,
) {
    val scene = session.scene
    val step = session.steps[phase.step]
    val question = scene.questions[step.questionIndex]
    val revealed = phase.question is QuestionPhase.Revealed
    val tried = (phase.question as? QuestionPhase.AnsweredWrong)?.tried.orEmpty()
    var line by remember(phase.step) { mutableStateOf(step.phrasing.spoken) }
    var subtitles by remember(phase.step) { mutableStateOf(false) }
    var glossed by remember { mutableStateOf<GlossToken?>(null) }
    fun play(spoken: SpokenLine, rate: Float = 1f) {
        line = spoken
        scenes.play(spoken, scene, rate)
    }
    LaunchedEffect(phase.step) { if (phase.question is QuestionPhase.Presenting) step.phrasing.spoken?.let { play(it) } }

    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        // The practice starts at the top of the window, under a light clock.
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(TujiColor.Ink))
        TopBar(session, phase, step, revealed, onClose)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(TujiSpace.S3),
            verticalArrangement = Arrangement.spacedBy(TujiSpace.S3),
        ) {
            line?.let { spoken ->
                Text(speakerLabel(step.phrasing.speaker), style = TujiType.label, color = TujiColor.Ink2)
                if (subtitles || revealed || tried.size > 1) {
                    GlossedLine(spoken.text, if (revealed) scene.gloss(spoken.text) else null, TujiType.h3) { glossed = it }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                    Pill(stringResource(R.string.scene_replay), { step.phrasing.spoken?.let { play(it) } })
                    if (!revealed) {
                        if (session.canAskAgain) Pill(stringResource(R.string.scene_say_again), { session.askAgain()?.let { play(it) } })
                        Pill(stringResource(R.string.scene_slow), {
                            session.noteHint()
                            play(spoken, 0.8f)
                        })
                        Pill(stringResource(R.string.scene_subtitles), {
                            subtitles = !subtitles
                            if (subtitles) session.noteHint()
                        }, pressed = subtitles)
                    }
                }
            }
            when (question.kind) {
                SceneQuestion.Kind.Listening -> if (!revealed) question.choices(step.phrasing.id).forEach { choice ->
                    val missed = choice.id in tried
                    Text(
                        choice.text.resolved(language),
                        style = TujiType.bodyStrong,
                        color = if (missed) TujiColor.Ink3 else TujiColor.Ink,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(TujiColor.Paper2)
                            .border(3.dp, if (missed) TujiColor.Alert else TujiColor.Paper2)
                            .tujiClickable(enabled = !missed) {
                                session.answer(choice.id)
                                if (!choice.correct) step.phrasing.spoken?.let { play(it) }
                            }
                            .padding(TujiSpace.S3),
                    )
                }
                SceneQuestion.Kind.Screen -> step.phrasing.screen?.let { screen ->
                    Text(question.goal.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                    ScreenMockView(screen, tried, if (revealed) question.correctChoice?.id else null) { session.answer(it) }
                }
            }
            if (revealed) {
                question.meaning?.let { Text(it.resolved(language), style = TujiType.bodySmStrong, color = TujiColor.Ink2) }
                Text(question.explanation.resolved(language), style = TujiType.bodySm, color = TujiColor.Ink2)
                Row(Modifier.defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                    Text(stringResource(R.string.scene_you_can_say), style = TujiType.label, color = TujiColor.Ink3)
                    Box(Modifier.weight(1f)) { GlossedLine(question.response.text, scene.gloss(question.response.text), TujiType.bodyStrong) { glossed = it } }
                    if (question.response.clip != null) {
                        ScenePlayButton(stringResource(R.string.scene_play_response), { scenes.play(question.response, scene) }, filled = false)
                    }
                }
                SceneWordList(related, onOpenWord)
            }
        }
        if (revealed) {
            val isLast = session.position?.let { it.first == it.second } ?: true
            StageGo(stringResource(if (isLast) R.string.scene_see_result else R.string.scene_next), { session.next() })
        }
    }
    GlossSheet(glossed, language) { glossed = null }
}

@Composable
private fun TopBar(session: ScenePracticeSession, phase: Phase.Practising, step: PracticeStep, revealed: Boolean, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(start = TujiSpace.S2, end = TujiSpace.S3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val closeLabel = stringResource(if (step.mode == PracticeMode.Review) R.string.scene_end_review else R.string.scene_end_practice)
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
private fun Pill(title: String, onClick: () -> Unit, pressed: Boolean = false) {
    Box(
        Modifier
            .height(36.dp)
            .background(if (pressed) TujiColor.Ink else TujiColor.Paper2, CircleShape)
            .tujiClickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(title, style = TujiType.label, color = if (pressed) TujiColor.Paper else TujiColor.Ink2)
    }
}
