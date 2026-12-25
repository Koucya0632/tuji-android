package app.tuji.android.scenes

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.GenericShape
import app.tuji.android.R
import app.tuji.android.core.design.TujiBorder
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiMotion
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.scenes.StageAnswer
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

// Moira behind the counter of a staged 問句, and what she says beside her
// (tuji-ios `StageClerkView`). She is a sticker cut off at the counter's edge,
// so the photo reads as having her behind it.

/** The most of the stage's width the figure takes, arms and all. */
internal const val CLERK_WIDEST = 0.46f

/** How tall the part above the counter is for its width: the head and the start of the chest. */
internal const val CLERK_ASPECT = 0.8f

/** The figure's width as a share of its square picture. */
private const val PICTURE_SHARE = 0.625f

/** Wide enough for 「かしこまりました。」 on one line, over a whisker if need be. */
private val NARROWEST = 146.dp

/** Listening, puzzled, nodding. `top` and `centre` are where the drawing starts and its middle, as fractions of its picture. */
enum class ClerkPose(@DrawableRes val res: Int, val top: Float, val centre: Float) {
    Listen(R.drawable.story_moira_listen, 0.0542f, 0.5036f),
    Confused(R.drawable.story_moira_confused, 0.0399f, 0.5016f),
    Nod(R.drawable.story_moira_nod, 0.0885f, 0.4960f),
}

data class StageClerk(val pose: ClerkPose, val bubble: Bubble?) {
    sealed interface Bubble {
        /** Bars while the line plays: its words would give it away. */
        data object Speaking : Bubble

        /** What is said back, with what it means. */
        data class Answer(val answer: StageAnswer, val meaning: String) : Bubble
    }
}

@Composable
internal fun StageClerkFigure(pose: ClerkPose, figure: Rect, reduceMotion: Boolean) {
    Crossfade(pose, animationSpec = if (reduceMotion) snap() else tween(TujiMotion.D2), label = "stageClerk", modifier = Modifier.fillMaxSize()) { shown ->
        val side = figure.width / PICTURE_SHARE
        val top = figure.top - shown.top * side
        with(LocalDensity.current) {
            Image(
                painterResource(shown.res),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .offset((figure.center.x - shown.centre * side).toDp(), top.toDp())
                    .size(side.toDp())
                    .drawWithContent { clipRect(bottom = figure.bottom - top) { this@drawWithContent.drawContent() } },
            )
        }
    }
}

/** Beside the head, on the side with more room. */
@Composable
internal fun StageBubble(clerk: StageClerk, figure: Rect, onLeft: Boolean, stageWidth: Float, reduceMotion: Boolean) {
    val fade = if (reduceMotion) snap<Float>() else tween(TujiMotion.D2)
    with(LocalDensity.current) {
        val room = if (onLeft) stageWidth - figure.right else figure.left
        val width = minOf(160.dp.toPx(), maxOf(NARROWEST.toPx(), room - TujiSpace.S3.toPx()))
        val x = if (onLeft) {
            minOf(figure.right + 6.dp.toPx(), stageWidth - width - TujiSpace.S2.toPx())
        } else {
            maxOf(figure.left - 6.dp.toPx() - width, TujiSpace.S2.toPx())
        }
        val middle = figure.top + figure.height * 0.45f
        Crossfade(
            clerk.bubble,
            animationSpec = fade,
            label = "stageBubble",
            // As tall as it needs, around the middle of the face.
            modifier = Modifier.layout { measurable, constraints ->
                val bubble = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(bubble.width, bubble.height) { bubble.place(x.roundToInt(), (middle - bubble.height / 2f).roundToInt()) }
            },
        ) { bubble ->
            if (bubble != null) Box(Modifier.width(width.toDp())) {
                val tail = if (onLeft) Alignment.CenterStart else Alignment.CenterEnd
                Box(
                    Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .background(TujiColor.Paper)
                        .border(TujiBorder.Bw1, TujiColor.Ink)
                        .padding(8.dp),
                    contentAlignment = if (bubble is StageClerk.Bubble.Speaking) Alignment.Center else Alignment.CenterStart,
                ) {
                    when (bubble) {
                        StageClerk.Bubble.Speaking -> SpeakingBars(reduceMotion)
                        is StageClerk.Bubble.Answer -> Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(bubble.answer.text, style = TujiType.bodyStrong.copy(fontSize = 14.sp), color = TujiColor.Ink)
                            Text(bubble.meaning, style = TujiType.bodySm, color = TujiColor.Ink2)
                        }
                    }
                }
                Canvas(Modifier.align(tail).offset(x = if (onLeft) (-9).dp else 9.dp).size(10.dp, 16.dp)) {
                    val base = if (onLeft) size.width else 0f
                    val tip = if (onLeft) 1f else size.width - 1f
                    val path = Path().apply {
                        moveTo(base, 1f)
                        lineTo(tip, size.height / 2)
                        lineTo(base, size.height - 1f)
                    }
                    drawPath(path, TujiColor.Paper)
                    drawPath(path, TujiColor.Ink, style = Stroke(TujiBorder.Bw1.toPx()))
                }
            }
        }
    }
}

private val BARS = listOf(12, 22, 30, 18, 28, 20, 12)

@Composable
private fun SpeakingBars(reduceMotion: Boolean) {
    val label = stringResource(R.string.scene_clerk_speaking)
    val turn by if (reduceMotion) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "speaking").animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(700, easing = LinearEasing)), label = "bars")
    }
    Canvas(Modifier.size(58.dp, 32.dp).semantics { contentDescription = label }) {
        val bar = 4.dp.toPx()
        BARS.forEachIndexed { index, height ->
            val wave = if (reduceMotion) 1f else 0.65f + 0.35f * sin(turn + index * 1.1f)
            val tall = height.dp.toPx() * wave
            drawRoundRect(TujiColor.Ink, Offset(index * 9.dp.toPx(), (size.height - tall) / 2), Size(bar, tall), CornerRadius(bar / 2))
        }
    }
}

/** An outline given as fractions of the photo. */
internal fun stageOutline(points: List<Pair<Float, Float>>) = GenericShape { size, _ ->
    points.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x * size.width, y * size.height) else lineTo(x * size.width, y * size.height) }
    close()
}
