package app.tuji.android.scenes

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.rememberReduceMotion
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.study.StorySuggestion
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin

// What the black box under the photo is made of (tuji-ios `StageBox`): what is
// being said, what the traveller can do about it, and why they are here.

/** The box's three rows, at the heights they keep through a visit. */
@Composable
internal fun ColumnScope.StageRows(saying: @Composable () -> Unit, doing: @Composable () -> Unit, why: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = rowsHeight(2, 32)), contentAlignment = Alignment.CenterStart) { saying() }
    Box(Modifier.fillMaxWidth().padding(top = TujiSpace.S1).heightIn(min = rowsHeight(2, 22)), contentAlignment = Alignment.CenterStart) { doing() }
    why()
}

/** That many rows of text, each `leading` sp high, at the size the user reads. */
@Composable
private fun rowsHeight(count: Int, leading: Int): Dp = with(LocalDensity.current) { (count * ceil(leading.sp.toPx())).toDp() }

// MARK: - What is being said

private val BARS = listOf(0.4f, 0.72f, 1f, 0.56f, 0.88f, 0.66f, 0.94f, 0.48f, 0.78f, 0.6f, 0.9f, 0.5f, 0.36f)

/** A line as it is heard: bars, because the words would give it away. `isLoud` while it plays. */
@Composable
internal fun StageBars(isLoud: Boolean) {
    val turn = if (isLoud && !rememberReduceMotion()) {
        rememberInfiniteTransition(label = "bars").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(700, easing = LinearEasing)), label = "turn")
    } else {
        null
    }
    Canvas(Modifier.fillMaxWidth().height(44.dp)) {
        val step = 13.dp.toPx()
        val bar = 5.dp.toPx()
        val count = floor((size.width + step - bar) / step).toInt()
        val left = (size.width - count * step + step - bar) / 2f
        repeat(count) { index ->
            val wave = turn?.let { 0.7f + 0.3f * sin(it.value + index * 1.1f) } ?: 1f
            val tall = size.height * BARS[index % BARS.size] * wave
            drawRect(TujiColor.Paper, Offset(left + index * step, (size.height - tall) / 2f), Size(bar, tall), alpha = if (isLoud) 1f else 0.36f)
        }
    }
}

/** The line written out, a size smaller when it would take a third row. */
@Composable
internal fun StageLine(text: String) {
    val rows = with(LocalDensity.current) { rowsHeight(2, 32).roundToPx() }
    FirstThatFits(
        Orientation.Vertical,
        { Text(text, style = TujiType.h2.leading(32), color = TujiColor.Paper) },
        { Text(text, style = TujiType.h3.leading(26), color = TujiColor.Paper) },
        within = rows,
    )
}

/** What the clerk says back, with what it means under it: null when that would only say the same again. */
@Composable
internal fun StageSaid(text: String, meaning: String?) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(text, style = TujiType.h2.leading(32), color = TujiColor.Paper)
        meaning?.let { Text(it, style = TujiType.body.leading(22), color = TujiColor.Paper3) }
    }
}

/** What happened, or what to do, in the traveller's own language. */
@Composable
internal fun StageNews(text: String, modifier: Modifier = Modifier, leading: Int = 26) {
    Text(text, style = TujiType.h3.leading(leading), color = TujiColor.Paper, modifier = modifier)
}

// MARK: - Why they are here

/** The words of a slip the shop has handed over, once something lies over it. */
internal data class SlipWords(val title: String, val lines: List<String>)

/**
 * 「這次」 in sight for the whole trip, because the replies are judged by it.
 * `now` is what is different at this 問句.
 */
@Composable
internal fun StagePremise(intent: String, modifier: Modifier = Modifier, now: String? = null, slip: SlipWords? = null) {
    Column(modifier.padding(top = TujiSpace.S3).heightIn(min = rowsHeight(2, 20)), verticalArrangement = Arrangement.spacedBy(TujiSpace.S1)) {
        now?.let { PremiseLine(stringResource(R.string.scene_now), it) }
        // It wraps between its lines, not inside one.
        slip?.let {
            PremiseLine(
                it.title,
                it.lines.joinToString("　", transform = StorySuggestion::unbreakable),
                Modifier.clearAndSetSemantics { contentDescription = (listOf(it.title) + it.lines).joinToString("　") },
            )
        }
        PremiseLine(stringResource(R.string.scene_you_want), intent)
    }
}

@Composable
private fun PremiseLine(name: String, words: String, modifier: Modifier = Modifier) {
    Text(
        buildAnnotatedString {
            withStyle(TujiType.headword(13.sp).toSpanStyle().merge(SpanStyle(color = TujiColor.Paper))) { append(name) }
            append("　$words")
        },
        style = TujiType.headwordRuby(13.sp).leading(20),
        color = TujiColor.Paper3,
        modifier = modifier,
    )
}

// MARK: - Buttons

/** Hear it again. */
@Composable
internal fun StageReplay(onClick: () -> Unit) {
    val label = stringResource(R.string.scene_replay)
    Box(
        Modifier.size(44.dp).background(TujiColor.Paper).tujiClickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // The arrow of 重試, turned back.
        TujiGlyph.Refresh(size = 20.dp, modifier = Modifier.scale(scaleX = -1f, scaleY = 1f))
    }
}

/** `air` is 8 on each side, or less on a phone with no room for it; there the words alone may have to do, with no `glyph`. */
@Composable
internal fun StageTool(title: String, onClick: () -> Unit, isOn: Boolean = false, air: Dp = 8.dp, glyph: (@Composable (Dp, Color) -> Unit)?) {
    val color = if (isOn) TujiColor.Ink else TujiColor.Paper
    Row(
        Modifier
            .background(if (isOn) TujiColor.Paper else Color.Transparent)
            .tujiClickable(onClick = onClick)
            .semantics { if (isOn) selected = true }
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = air),
        horizontalArrangement = Arrangement.spacedBy(air - 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph?.invoke(17.dp, color)
        Text(title, style = TujiType.label.leading(18), color = color, maxLines = 1, softWrap = false)
    }
}

/** The one thing to do next, in the one bright yellow on the screen. */
@Composable
internal fun StageGo(title: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(TujiColor.Current)
            .tujiClickable(onClick = onClick)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 20.dp, vertical = TujiSpace.S2),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = TujiType.h3.leading(24), color = TujiColor.Ink, modifier = Modifier.weight(1f))
        TujiGlyph.ArrowRight(size = 20.dp)
    }
}

/** A choice beside the yellow one, or, `isShared`, one of several alike that share the row. */
@Composable
internal fun StageAside(title: String, onClick: () -> Unit, modifier: Modifier = Modifier, isShared: Boolean = false) {
    Box(
        modifier
            .border(1.5.dp, TujiColor.Paper)
            .tujiClickable(onClick = onClick)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = if (isShared) 6.dp else 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        OneRow(title, listOf(18, 16, 14, 13), TujiColor.Paper)
    }
}
