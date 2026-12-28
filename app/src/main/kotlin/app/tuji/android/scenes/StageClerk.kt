package app.tuji.android.scenes

import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.tuji.android.R
import app.tuji.android.core.design.TujiMotion
import app.tuji.android.core.design.rememberReduceMotion
import app.tuji.android.core.scenes.StageRect

// Moira behind the counter of a staged 場面 (tuji-ios `StageClerkView`). She is
// a sticker cut off at the counter's edge, so the photo reads as having her
// behind it. The pose follows the answer: listening, puzzled, nodding.

/** The figure's width as a share of its square picture. */
private const val PICTURE_SHARE = 0.625f

/** `top` and `centre` are where the drawing starts and its middle, as fractions of its picture. */
internal enum class ClerkPose(@DrawableRes val res: Int, val top: Float, val centre: Float) {
    Greet(R.drawable.story_moira_greet, 0.0558f, 0.5040f),
    Listen(R.drawable.story_moira_listen, 0.0542f, 0.5036f),
    Confused(R.drawable.story_moira_confused, 0.0399f, 0.5016f),
    Nod(R.drawable.story_moira_nod, 0.0885f, 0.4960f),
    Point(R.drawable.story_moira_point, 0.0542f, 0.5351f),
    Goodbye(R.drawable.story_moira_goodbye, 0.0542f, 0.5088f),
}

/** `figure` runs from the top of her head down to the counter. */
@Composable
internal fun StageClerkFigure(pose: ClerkPose, figure: StageRect) {
    Crossfade(
        pose,
        animationSpec = if (rememberReduceMotion()) snap() else tween(TujiMotion.D2, easing = TujiMotion.EaseOut),
        label = "stageClerk",
        modifier = Modifier.fillMaxSize(),
    ) { shown ->
        val side = figure.width / PICTURE_SHARE
        val top = figure.top - shown.top * side
        Image(
            painterResource(shown.res),
            contentDescription = null,
            modifier = Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset((figure.centerX - shown.centre * side).dp, top.dp)
                .size(side.dp)
                .drawWithContent { clipRect(bottom = (figure.bottom - top).dp.toPx()) { this@drawWithContent.drawContent() } },
        )
    }
}

/** An outline given as fractions of the photo. */
internal fun stageOutline(points: List<Pair<Float, Float>>) = GenericShape { size, _ ->
    points.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x * size.width, y * size.height) else lineTo(x * size.width, y * size.height) }
    close()
}
