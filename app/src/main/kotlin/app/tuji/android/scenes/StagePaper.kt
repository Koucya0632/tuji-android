package app.tuji.android.scenes

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.tuji.android.R
import app.tuji.android.assistant.ShadowingButton
import app.tuji.android.assistant.ShadowingFeedback
import app.tuji.android.assistant.ShadowingRecorder
import app.tuji.android.assistant.rememberMicrophone
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.FuriganaSegment
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.GlossToken
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.core.scenes.StageReply

// What was said, on one sheet of paper (tuji-ios `StagePaper`): at the reveal
// of a 問句, and as the list at the end of a visit. It never climbs past the
// buttons in the corners; what does not fit scrolls inside it.

/** `fold` is at its foot, always in sight: the rows are what gives way. */
@Composable
internal fun StagePaper(fold: (@Composable () -> Unit)? = null, rows: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().background(TujiColor.Paper).border(1.5.dp, TujiColor.Ink)) {
        Column(
            Modifier.weight(1f, fill = false).moreBelow(scroll).verticalScroll(scroll).padding(start = TujiSpace.S3, top = 12.dp, end = TujiSpace.S3),
            content = rows,
        )
        fold?.let { Column(Modifier.padding(horizontal = TujiSpace.S3)) { it() } }
    }
}

/** A bar down the right edge while the paper is longer than its room. Compose draws none of its own. */
private fun Modifier.moreBelow(scroll: ScrollState) = drawWithContent {
    drawContent()
    if (scroll.maxValue == 0 || scroll.maxValue == Int.MAX_VALUE) return@drawWithContent
    val whole = size.height + scroll.maxValue
    val wide = 3.dp.toPx()
    drawRect(TujiColor.Ink3, Offset(size.width - wide - 3.dp.toPx(), size.height * scroll.value / whole), Size(wide, size.height * size.height / whole))
}

/** The row that folds the rest of the paper away, or opens it. */
@Composable
internal fun StagePaperFold(title: String, isOpen: Boolean, onToggle: () -> Unit) {
    SceneRule()
    Row(
        Modifier.fillMaxWidth().tujiClickable(onClick = onToggle).defaultMinSize(minHeight = 44.dp),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (isOpen) stringResource(R.string.scene_fold) else title, style = TujiType.label.leading(18), color = TujiColor.Ink, modifier = Modifier.weight(1f))
        TujiGlyph.ChevronUp(size = 16.dp, tint = TujiColor.Ink, modifier = if (isOpen) Modifier.rotate(180f) else Modifier)
    }
}

/**
 * The reveal of a 問句: what they said and what you said, then why, and the
 * 圖鑑 words in it.
 */
@Composable
internal fun StageAnswerPaper(
    scenes: Scenes,
    scene: PracticeScene,
    question: SceneQuestion,
    speaker: Phrasing.Speaker,
    /** The line as it was last heard. Null for a screen with nothing said over it. */
    line: SpokenLine?,
    /** What the traveller said. Null for something done. */
    said: StageReply?,
    words: List<SceneWord>,
    /** Open from the start after a miss or a hint. */
    opensAtOnce: Boolean,
    language: UiLanguage,
    onOpenWord: (String) -> Unit,
    onPick: (GlossToken) -> Unit,
) {
    // With neither line to keep in sight there is nothing to fold down to.
    val hasLines = line != null || said != null
    var isOpen by rememberSaveable { mutableStateOf(!hasLines || opensAtOnce) }
    val you = stringResource(R.string.scene_walk_you)
    val notes = stringResource(R.string.scene_notes)
    val word = stringResource(R.string.scene_word)
    val names = listOfNotNull(speakerLabel(speaker).takeIf { line != null }, you.takeIf { said != null }, notes, word.takeIf { words.isNotEmpty() })
    val column = widest(names)
    StagePaper(
        fold = if (hasLines) {
            {
                StagePaperFold(stringResource(if (words.isEmpty()) R.string.scene_notes else R.string.scene_notes_words), isOpen) { isOpen = !isOpen }
            }
        } else {
            null
        },
    ) {
        line?.let {
            PaperRow(speakerLabel(speaker), column, isFirst = true) {
                PaperLine(it.text, question.meaning?.resolved(language)?.takeIf { question.kind == SceneQuestion.Kind.Listening }, scene, onPick, Modifier.weight(1f))
                ScenePlayButton(stringResource(R.string.scene_replay), { scenes.play(it, scene) })
            }
        }
        said?.let { reply ->
            PaperRow(you, column, isFirst = line == null) { SaidLine(scenes, scene, reply, language, onPick) }
        }
        if (isOpen) {
            PaperRow(notes, column, isFirst = !hasLines) {
                Text(question.explanation.resolved(language), style = TujiType.bodySm.leading(22), color = TujiColor.Ink, modifier = Modifier.weight(1f))
            }
            words.forEachIndexed { index, item ->
                PaperRow(word.takeIf { index == 0 }, column) {
                    SceneWordRow(item, opens = true, modifier = Modifier.weight(1f).tujiClickable { onOpenWord(item.word.id) })
                }
            }
        }
    }
}

/** The names down the left of the paper take as much room as the longest. */
@Composable
private fun widest(names: List<String>): Dp {
    val measurer = rememberTextMeasurer()
    val style = TujiType.label
    return with(LocalDensity.current) { maxOf(32.dp, names.maxOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() + 1.dp) }
}

/** `name` is null where the row above has it already. */
@Composable
private fun PaperRow(name: String?, column: Dp, isFirst: Boolean = false, content: @Composable RowScope.() -> Unit) {
    if (!isFirst) SceneRule()
    Row(
        Modifier.fillMaxWidth().padding(top = if (isFirst) 0.dp else TujiSpace.S2, bottom = TujiSpace.S2),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
    ) {
        Text(name.orEmpty(), style = TujiType.label.leading(22), color = TujiColor.Ink, maxLines = 1, softWrap = false, modifier = Modifier.width(column))
        content()
    }
}

/** A line of the visit with its words to tap, and what it means. */
@Composable
private fun PaperLine(text: String, meaning: String?, scene: PracticeScene, onPick: (GlossToken) -> Unit, modifier: Modifier) {
    Column(modifier) {
        GlossedLine(text, scene.gloss(text), TujiType.bodyStrong.leading(22), onPick = onPick)
        meaning?.let { Text(it, style = TujiType.headwordRuby(13.sp).leading(20), color = TujiColor.Ink2) }
    }
}

/** What the traveller said, to hear again and to say out loud. The practice never hears of that. */
@Composable
private fun RowScope.SaidLine(scenes: Scenes, scene: PracticeScene, reply: StageReply, language: UiLanguage, onPick: (GlossToken) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { ShadowingRecorder(context, scope) }
    val shadowing by recorder.state.collectAsState()
    val microphone = rememberMicrophone(refused = { recorder.denied(LINE) })
    // Any clip, their line included, closes the mic.
    val plays by scenes.plays.collectAsState()
    LaunchedEffect(plays) { recorder.interrupt() }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { recorder.interrupt() }

    Column(Modifier.weight(1f)) {
        Row(horizontalArrangement = Arrangement.spacedBy(TujiSpace.S1)) {
            PaperLine(reply.text, reply.meaning.resolved(language), scene, onPick, Modifier.weight(1f).padding(end = TujiSpace.S1))
            ScenePlayButton(stringResource(R.string.scene_walk_replay), { scenes.say(reply, scene) })
            val listening = shadowing.isActive(LINE)
            ShadowingButton(listening, size = 44.dp, fill = TujiColor.Paper2) {
                if (listening) {
                    recorder.stop()
                } else {
                    scenes.stop()
                    microphone { recorder.start(reply, scene) }
                }
            }
        }
        ShadowingFeedback(shadowing.phase, R.string.scene_phone_caught)
    }
}

/** The recorder tells lines apart by number; there is only the one here. */
private const val LINE = 0

internal fun ShadowingRecorder.start(reply: StageReply, scene: PracticeScene) =
    start(LINE, reply.text, scene.destination.language, scene.gloss(reply.text)?.map { FuriganaSegment(it.t, it.r) })
