package app.tuji.android.scenes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiMotion
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.rememberReduceMotion
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.GlossToken
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneQuestion

/**
 * 進店前看一眼 (tuji-ios `SceneLookList`): what they will ask, one line each.
 * Tapping a line plays it and opens what you say back and the words in it, one
 * line at a time. `isHere` is false until every clip is on the phone: the
 * lines open without sound.
 */
@Composable
internal fun SceneLookList(
    scenes: Scenes,
    scene: PracticeScene,
    language: UiLanguage,
    isHere: Boolean,
    relatedWords: (List<String>) -> List<SceneWord>,
    onOpenWord: (String) -> Unit,
    onPick: (GlossToken) -> Unit,
) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val reduceMotion = rememberReduceMotion()
    Column(Modifier.fillMaxWidth().padding(start = TujiSpace.S4, end = TujiSpace.S4, bottom = TujiSpace.S4)) {
        Text(
            stringResource(R.string.scene_look),
            style = TujiType.h3.leading(24),
            color = TujiColor.Ink,
            modifier = Modifier.padding(top = TujiSpace.S4, bottom = 14.dp).semantics { heading() },
        )
        scene.questions.forEach { question ->
            val isOpen = opened == question.id.raw
            SceneRule()
            LookRow(scene, question, language, isOpen, isHere, onPick) {
                opened = question.id.raw.takeUnless { isOpen }
                val line = question.lookLine
                if (!isOpen && isHere && line != null) scenes.play(line, scene) else scenes.stop()
            }
            AnimatedVisibility(
                isOpen,
                enter = if (reduceMotion) EnterTransition.None else fadeIn(TujiMotion.ease(TujiMotion.D2)) + expandVertically(TujiMotion.ease(TujiMotion.D2)),
                exit = if (reduceMotion) ExitTransition.None else fadeOut(TujiMotion.ease(TujiMotion.D2)) + shrinkVertically(TujiMotion.ease(TujiMotion.D2)),
            ) {
                Inside(scenes, scene, question, language, isHere, relatedWords(question.wordIds), onOpenWord, onPick)
            }
        }
        if (isHere) {
            SceneRule()
            SceneOfflineNote(stringResource(R.string.scene_offline), Modifier.padding(top = TujiSpace.S3))
        }
    }
}

@Composable
private fun LookRow(
    scene: PracticeScene,
    question: SceneQuestion,
    language: UiLanguage,
    isOpen: Boolean,
    isHere: Boolean,
    onPick: (GlossToken) -> Unit,
    onClick: () -> Unit,
) {
    val line = question.lookLine
    val expanded = stringResource(R.string.scene_expanded)
    Row(
        Modifier
            .fillMaxWidth()
            .tujiClickable(onClick = onClick)
            .semantics { if (isOpen) stateDescription = expanded }
            .defaultMinSize(minHeight = 68.dp)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // A screen with nothing said over it goes by what is on it.
            GlossedLine(
                line?.text ?: question.firstPhrasing?.screen?.heading.orEmpty(),
                line?.takeIf { isOpen }?.let { scene.gloss(it.text) },
                TujiType.h3.leading(24),
                onElsewhere = onClick,
                onPick = onPick,
            )
            question.meaning?.let { Text(it.resolved(language), style = TujiType.bodySm.leading(18), color = TujiColor.Ink2) }
        }
        val ink = if (isOpen) TujiColor.Ink else TujiColor.Ink3
        Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
            if (line == null) TujiGlyph.Portrait(size = 18.dp, tint = ink) else if (isHere) SceneSpeaker(14.dp, ink)
        }
    }
}

// MARK: - What it opens

@Composable
private fun Inside(
    scenes: Scenes,
    scene: PracticeScene,
    question: SceneQuestion,
    language: UiLanguage,
    isHere: Boolean,
    related: List<SceneWord>,
    onOpenWord: (String) -> Unit,
    onPick: (GlossToken) -> Unit,
) {
    Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Part(stringResource(R.string.scene_response)) {
            Column(Modifier.weight(1f).alignByBaseline()) {
                scene.ways(question.response).forEach { way -> GlossedLine(way.text, way.tokens, TujiType.bodyStrong.leading(22), onPick = onPick) }
                if (question.kind == SceneQuestion.Kind.Screen) {
                    if (question.lookLine == null) question.firstPhrasing?.screen?.let {
                        ScreenMockThumbnail(it, question.correctChoice?.id, Modifier.padding(vertical = 6.dp))
                    }
                    Text(stringResource(R.string.scene_screens_vary), style = TujiType.headwordRuby(13.sp).leading(20), color = TujiColor.Ink2)
                }
            }
            // Under the row's own speaker, and no taller than the line beside it.
            if (question.response.clip != null && isHere) Box(Modifier.size(22.dp, 22.dp).wrapContentSize(unbounded = true)) {
                ScenePlayButton(stringResource(R.string.scene_play_response), { scenes.play(question.response, scene) }, filled = false)
            }
        }
        related.forEachIndexed { index, item ->
            Part(stringResource(R.string.scene_word).takeIf { index == 0 }, Modifier.tujiClickable { onOpenWord(item.word.id) }) {
                SceneWordRow(item, Modifier.weight(1f).alignByBaseline())
            }
        }
    }
}

/** What it is, in a column of its own, then the thing itself. */
@Composable
private fun Part(name: String?, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name.orEmpty(), style = TujiType.headwordRuby(13.sp).leading(20), color = TujiColor.Ink2, modifier = Modifier.width(40.dp).alignByBaseline())
        content()
    }
}
