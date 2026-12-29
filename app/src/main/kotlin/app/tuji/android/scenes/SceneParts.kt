package app.tuji.android.scenes

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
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
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.form.TujiSheet
import app.tuji.android.gloss.lineBoxes

// The pieces every 場面 screen shares, as tuji-ios's SceneCopy and SceneGloss draw them.

/**
 * Every row `height` sp high, a lone one included, as the drawings have them.
 * Left alone, the CJK faces ask for nearly half as much again as their size.
 */
internal fun TextStyle.leading(height: Int): TextStyle = copy(
    lineHeight = height.sp,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** 店員／職員／收銀機／螢幕. */
@Composable
internal fun speakerLabel(speaker: Phrasing.Speaker): String = stringResource(
    when (speaker) {
        Phrasing.Speaker.Clerk -> R.string.scene_speaker_clerk
        Phrasing.Speaker.Staff -> R.string.scene_speaker_staff
        Phrasing.Speaker.Register -> R.string.scene_speaker_register
        Phrasing.Speaker.Screen -> R.string.scene_speaker_screen
    },
)

/** Who says it. */
@Composable
internal fun speakerLabel(phrasing: Phrasing, language: UiLanguage): String =
    phrasing.speakerName?.resolved(language) ?: speakerLabel(phrasing.speaker)

@Composable
internal fun SceneSpeakerTag(name: String) {
    Text(
        name,
        style = TujiType.label,
        color = TujiColor.Ink2,
        modifier = Modifier.background(TujiColor.Paper2).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

enum class Segment { Done, Current, Todo }

/** One segment per question: practised, the one on screen, still to come. */
@Composable
internal fun SceneSegments(segments: List<Segment>, modifier: Modifier = Modifier, spacing: Dp = 3.dp) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(spacing)) {
        segments.forEach { segment ->
            val color = when (segment) {
                Segment.Done -> TujiColor.Accumulation
                Segment.Current -> TujiColor.Current
                Segment.Todo -> TujiColor.Paper3
            }
            Box(Modifier.weight(1f).height(4.dp).background(color))
        }
    }
}

internal fun practisedSegments(practised: List<Boolean>) = practised.map { if (it) Segment.Done else Segment.Todo }

/** The speaker in the middle of its room: the glyph draws its waves past its own right edge. */
@Composable
internal fun SceneSpeaker(size: Dp, tint: Color = TujiColor.Ink) = TujiGlyph.Speaker(size, tint, Modifier.offset(x = size * -0.18f))

/** The square speaker button every line uses. */
@Composable
internal fun ScenePlayButton(label: String, onClick: () -> Unit, filled: Boolean = true) {
    Box(
        Modifier
            .size(44.dp)
            .background(if (filled) TujiColor.Paper2 else Color.Transparent)
            .tujiClickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        SceneSpeaker(16.dp)
    }
}

@Composable
internal fun SceneRule() = Box(Modifier.fillMaxWidth().height(1.dp).background(TujiColor.Rule))

// MARK: - 點詞翻譯

/**
 * A Japanese line whose words can be tapped for their reading and meaning.
 * `tokens` is null when the line is not to be opened yet (before answering).
 * `onElsewhere` gets the taps beside those words, where the line is part of
 * something that can be pressed itself.
 * The rule under a word is dotted, as the dictionary's sentences draw it
 * (`InteractiveSentenceText`): Compose's own underline is solid.
 */
@Composable
internal fun GlossedLine(text: String, tokens: List<GlossToken>?, style: TextStyle, onElsewhere: () -> Unit = {}, onPick: (GlossToken) -> Unit) {
    if (tokens == null) {
        Text(text, style = style, color = TujiColor.Ink)
        return
    }
    val ranges = remember(tokens) {
        var at = 0
        tokens.map { token -> (at until at + token.t.length).also { at += token.t.length } }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val elsewhere by rememberUpdatedState(onElsewhere)
    Text(
        text,
        style = style,
        color = TujiColor.Ink,
        onTextLayout = { layout = it },
        modifier = Modifier
            .semantics {
                // TalkBack has no place to tap inside a line.
                customActions = tokens.filter { it.m != null }.map { token ->
                    CustomAccessibilityAction(token.t) {
                        onPick(token)
                        true
                    }
                }
            }
            .pointerInput(tokens) {
                detectTapGestures { position ->
                    val offset = layout?.getOffsetForPosition(position)
                    val token = tokens.getOrNull(ranges.indexOfFirst { offset != null && offset in it })?.takeIf { it.m != null }
                    if (token != null) onPick(token) else elsewhere()
                }
            }
            .drawWithContent {
                drawContent()
                val result = layout ?: return@drawWithContent
                val dash = PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 2.5.dp.toPx()), 0f)
                tokens.forEachIndexed { index, token ->
                    if (token.m == null) return@forEachIndexed
                    lineBoxes(result, ranges[index]).forEach { (rect, baseline) ->
                        val y = baseline + 3.dp.toPx()
                        drawLine(TujiColor.Ink3, Offset(rect.left, y), Offset(rect.right, y), 1.dp.toPx(), pathEffect = dash)
                    }
                }
            },
    )
}

/** What a tapped word means. */
@Composable
internal fun GlossSheet(token: GlossToken?, language: UiLanguage, onDismiss: () -> Unit) {
    token ?: return
    TujiSheet(title = stringResource(R.string.scene_gloss_title), onDismiss = onDismiss, maxHeight = 280.dp) {
        Column(Modifier.fillMaxWidth().padding(TujiSpace.S4), verticalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
            Text(token.t, style = TujiType.h2, color = TujiColor.Ink)
            token.r?.let { Text(it, style = TujiType.bodySm, color = TujiColor.Ink2) }
            token.m?.let { Text(it.resolved(language), style = TujiType.bodyStrong, color = TujiColor.Ink) }
        }
    }
}
