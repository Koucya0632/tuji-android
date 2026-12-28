package app.tuji.android.scenes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.ScenePracticeSession
import app.tuji.android.core.scenes.ScenePracticeSession.QuestionResult
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SceneStatus

// 完成頁 (tuji-ios `SceneDoneView`): how the visit went, on paper laid on the
// same counter, with Moira saying goodbye behind it. The ones missed come
// first; the rest are folded away. Under them, where to go next: 走一遍, and for
// a non-member the 永久會員 offer with only what it already gives (場面練習方案
// §3: no scene that is not out yet).

/** The paper on the counter. */
@Composable
internal fun SceneDonePaper(
    scenes: Scenes,
    scene: PracticeScene,
    summary: ScenePracticeSession.Summary,
    language: UiLanguage,
    isMember: Boolean,
    onUnlock: () -> Unit,
    walkRow: @Composable (PracticeScene, Modifier) -> Unit,
) {
    val results = summary.results
    val again = results.filter { it.needsAnotherLook }
    // Nothing to fold with only one, or when all of them need another look.
    val folds = results.size > 1 && again.size < results.size
    var showsAll by rememberSaveable { mutableStateOf(false) }
    StagePaper {
        Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(score(scene, summary, language), style = TujiType.h3.leading(24), color = TujiColor.Ink, modifier = Modifier.semantics { heading() })
            standing(summary)?.let { Text(it, style = TujiType.bodySm.leading(20), color = TujiColor.Ink2) }
        }
        (if (folds && !showsAll) again else results).forEach { result ->
            SceneRule()
            ResultRow(scenes, scene, result, language)
        }
        if (folds) StagePaperFold(stringResource(R.string.scene_show_all, results.size), showsAll) { showsAll = !showsAll }
        walkRow(scene, Modifier.acrossPaper())
        if (!isMember) MemberOffer(onUnlock)
    }
}

/** Out over the paper's margins, to its edges. */
private fun Modifier.acrossPaper() = layout { measurable, constraints ->
    val margin = (TujiSpace.S3 - 1.5.dp).roundToPx()
    val band = measurable.measure(constraints.offset(horizontal = margin * 2))
    layout(constraints.maxWidth, band.height) { band.place(-margin, 0) }
}

@Composable
private fun score(scene: PracticeScene, summary: ScenePracticeSession.Summary, language: UiLanguage): String {
    val score = summary.score ?: return stringResource(R.string.scene_finished, scene.title.resolved(language))
    val isAll = score.understood == score.total
    return when {
        summary.results.size == 1 ->
            stringResource(if (!isAll) R.string.scene_one_again else if (summary.isRetry) R.string.scene_one_now else R.string.scene_one_first)
        isAll -> stringResource(if (summary.isRetry) R.string.scene_all_now else R.string.scene_all_first, score.total)
        else -> stringResource(if (summary.isRetry) R.string.scene_some_now else R.string.scene_some_first, score.total, score.understood)
    }
}

/** When they come back, and how it went last time. */
@Composable
private fun standing(summary: ScenePracticeSession.Summary): String? {
    // One line has no tally to set beside the last one.
    val isOne = summary.results.size == 1
    val status = summary.status
    val next = when {
        summary.dueTomorrow > 0 ->
            if (isOne) stringResource(R.string.scene_review_tomorrow) else stringResource(R.string.scene_back_tomorrow, summary.dueTomorrow)
        status is SceneStatus.ReviewLater -> reviewLabel(status.due)
        status == SceneStatus.Complete -> stringResource(R.string.scene_reviewed_all)
        else -> null
    }
    val last = summary.before?.takeUnless { isOne }?.let { stringResource(R.string.scene_last_time, it) }
    return listOfNotNull(next, last).joinToString(" · ").ifEmpty { null }
}

/** What was said, what it asks, how it went, and the line to hear again. */
@Composable
private fun ResultRow(scenes: Scenes, scene: PracticeScene, result: QuestionResult, language: UiLanguage) {
    val line = result.line
    // In very large type it would leave the line no room beside it.
    val isUnder = LocalDensity.current.fontScale >= 1.5f
    val apart = Arrangement.spacedBy(TujiSpace.S2)
    Row(Modifier.fillMaxWidth().padding(vertical = TujiSpace.S1), apart, Alignment.CenterVertically) {
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, apart, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // A screen with nothing said over it goes by what is on it.
                Text(line?.text ?: result.question.firstPhrasing?.screen?.heading.orEmpty(), style = TujiType.bodySmStrong.leading(20), color = TujiColor.Ink)
                result.question.meaning?.let { Text(it.resolved(language), style = TujiType.headwordRuby(13.sp).leading(18), color = TujiColor.Ink2) }
                if (isUnder) Mark(result)
            }
            if (!isUnder) Mark(result)
        }
        if (line != null) ScenePlayButton(stringResource(R.string.scene_play), { scenes.play(line, scene) }) else Spacer(Modifier.size(44.dp))
    }
}

@Composable
private fun Mark(result: QuestionResult) {
    val listening = result.question.kind == SceneQuestion.Kind.Listening
    Text(
        when {
            result.wrongTries > 0 && listening -> stringResource(R.string.scene_missed)
            result.wrongTries > 0 -> stringResource(R.string.scene_wrong_times, result.wrongTries)
            result.usedHint -> stringResource(R.string.scene_used_hint)
            else -> stringResource(if (listening) R.string.scene_understood else R.string.scene_correct)
        },
        style = TujiType.label.leading(18),
        color = if (result.wrongTries > 0) TujiColor.AlertDeep else if (result.usedHint) TujiColor.Ink2 else TujiColor.AccumulationDeep,
        maxLines = 1,
    )
}

@Composable
private fun MemberOffer(onUnlock: () -> Unit) {
    SceneRule()
    Row(
        Modifier.fillMaxWidth().tujiClickable(onClick = onUnlock).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.scene_see_lifetime), style = TujiType.bodySmStrong.leading(20), color = TujiColor.Ink)
            Text(stringResource(R.string.scene_member_offer), style = TujiType.headwordRuby(13.sp).leading(18), color = TujiColor.Ink2)
        }
        TujiGlyph.ChevronUp(size = 16.dp, tint = TujiColor.Ink, modifier = Modifier.rotate(90f))
    }
}

/** The box under it: the goodbye, and what to do now. `onRetry` goes over the missed 問句. */
@Composable
internal fun ColumnScope.SceneDoneWords(scene: PracticeScene, summary: ScenePracticeSession.Summary, onRetry: () -> Unit, onDone: () -> Unit) {
    val missed = summary.results.count { it.canRetry }
    val goodbye = when (scene.destination) {
        Destination.JAPAN -> "ありがとうございました。"
        Destination.AUSTRALIA -> "Thank you."
    }
    StageRows(
        saying = { StageSaid(goodbye, stringResource(R.string.scene_thanks).takeIf { it != goodbye }) },
        doing = {},
    ) {
        Spacer(Modifier.weight(1f))
        if (missed > 0) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
                StageAside(stringResource(R.string.scene_done), onDone, Modifier.fillMaxHeight())
                StageGo(stringResource(R.string.scene_retry_missed, missed), onRetry, Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            StageGo(stringResource(R.string.scene_done), onDone)
        }
    }
}

/** Who serves the traveller here: the first person to speak. */
internal val PracticeScene.host: Phrasing.Speaker
    get() = questions.asSequence().flatMap { it.phrasings }.map { it.speaker }
        .firstOrNull { it == Phrasing.Speaker.Clerk || it == Phrasing.Speaker.Staff } ?: Phrasing.Speaker.Clerk
