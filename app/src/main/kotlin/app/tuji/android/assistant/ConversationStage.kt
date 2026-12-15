package app.tuji.android.assistant

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.tuji.android.TujiApplication
import app.tuji.android.core.design.MascotPose
import app.tuji.android.core.design.TujiBorder
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.rememberReduceMotion
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.StageBackdrop
import app.tuji.android.scenes.StageBackdropView
import app.tuji.android.scenes.StagePhoto

/**
 * A photo backdrop with Moira standing in it, a name tag and a dialogue box —
 * iOS's `ConversationStage`.
 *
 * Shared on purpose: it knows nothing about 走一遍, so topic chat can use it
 * too. The caller supplies the photo (a `scene-bg-…` name), the pose, the tag
 * (「店員 · Moira」) and the line, and gives it the height; iOS gives the stage
 * [ConversationStageLayout.HEIGHT_FRACTION] of the screen and the answer area
 * the rest.
 *
 * [behindCounter] stands her behind the counter: she is cropped at the
 * photo's counter edge, so the counter hides her lower half. A photo with no
 * counter to stand behind (a kiosk, a table) shows her in full instead of
 * cropped at a wrong line.
 */
@Composable
fun ConversationStage(
    background: String,
    pose: MascotPose,
    nameTag: String,
    behindCounter: Boolean,
    modifier: Modifier = Modifier,
    /** Where the photo is and where its counter is: the 場面's own, for one downloaded with it. */
    media: SceneMedia = SceneMedia.Bundled,
    line: @Composable () -> Unit,
) {
    val scenes = (LocalContext.current.applicationContext as TujiApplication).scenes
    val reduceMotion = rememberReduceMotion()
    BoxWithConstraints(modifier.clipToBounds()) {
        val density = LocalDensity.current
        val stage = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val counterY = ConversationStageLayout.counterY(stage, background, media)
        val behind = behindCounter && counterY != null
        StageBackdropView(scenes, background, emptyList(), null, media, Modifier.fillMaxSize())
        Crossfade(
            targetState = pose,
            animationSpec = if (reduceMotion) snap() else tween(200),
            label = "stageMoira",
            modifier = Modifier.fillMaxSize(),
        ) { shown ->
            val canvas = ConversationStageLayout.canvas(shown, ConversationStageLayout.spriteFrame(stage, counterY ?: stage.height, behind, shown))
            // Cropped in the sprite's own space, before it is moved into place:
            // the counter hides her legs, so she reads as standing behind it.
            val cropAt = ConversationStageLayout.cropHeight(canvas, counterY, behind)
            with(density) {
                Image(
                    painterResource(shown.res),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .offset(canvas.left.toDp(), canvas.top.toDp())
                        .size(canvas.width.toDp(), canvas.height.toDp())
                        .drawWithContent { clipRect(bottom = cropAt) { this@drawWithContent.drawContent() } },
                )
            }
        }
        val cap = with(density) { ConversationStageLayout.dialogueMaxHeight(stage.height).toDp() }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = TujiSpace.S3)
                .padding(bottom = TujiSpace.S3)
                .heightIn(max = cap),
        ) {
            Text(
                nameTag,
                style = TujiType.bodySmStrong,
                color = TujiColor.Ink,
                maxLines = 1,
                modifier = Modifier
                    .zIndex(1f)
                    .offset(x = TujiSpace.S3, y = 1.dp)
                    .background(TujiColor.AccumulationSoft)
                    .border(TujiBorder.Bw1, TujiColor.Ink)
                    .padding(horizontal = TujiSpace.S3, vertical = TujiSpace.S1),
            )
            // A long line scrolls inside the box, so it never grows over Moira.
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .background(TujiColor.Paper)
                    .border(TujiBorder.Bw1, TujiColor.Ink)
                    .verticalScroll(rememberScrollState())
                    .padding(TujiSpace.S3),
            ) { line() }
        }
    }
}

/** Where Moira stands in the stage, and what the dialogue may take. Pure, in pixels. */
object ConversationStageLayout {
    /** The stage takes this share of the screen; the answer area gets the rest. */
    const val HEIGHT_FRACTION = 0.45f

    /** The dialogue never grows past this share of the stage; a longer line scrolls inside it. */
    const val DIALOGUE_SHARE = 0.36f

    fun dialogueMaxHeight(stageHeight: Float) = stageHeight * DIALOGUE_SHARE

    /** Where a pose's drawn pixels start and stop, as fractions of its square image. */
    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /**
     * Measured off the artwork (alpha above 40), because the images have
     * transparent margins that differ per pose: a head top lined up by frame
     * would sit at a different height for each.
     */
    fun bounds(pose: MascotPose): Bounds = when (pose) {
        MascotPose.Wave -> Bounds(0.168f, 0.090f, 0.830f, 0.908f)
        MascotPose.Think -> Bounds(0.172f, 0.090f, 0.865f, 0.908f)
        MascotPose.Cheer -> Bounds(0.148f, 0.090f, 0.854f, 0.910f)
        MascotPose.Peek -> Bounds(0.127f, 0.305f, 0.902f, 0.924f)
        MascotPose.Sleep -> Bounds(0.080f, 0.369f, 0.920f, 0.918f)
        MascotPose.Face -> Bounds(0.162f, 0.111f, 0.852f, 0.891f)
    }

    /** The widest of the standing poses, as a share of the square image. */
    private const val WIDEST_POSE = 0.71f

    /** Head-to-feet height of a standing pose, as a share of the square image. */
    private const val FIGURE_HEIGHT = 0.82f

    /** Head-to-feet height as a multiple of the frame's width. */
    internal const val FIGURE_ASPECT = FIGURE_HEIGHT / WIDEST_POSE

    /**
     * How much of the figure, from the head down, shows when the counter hides
     * the rest: the head and the start of the chest, so the chin and neck meet
     * the counter's back edge.
     */
    internal const val VISIBLE_SHARE = 0.62f

    /** Where the counter's back edge falls in the stage, or null for a photo with no counter. */
    fun counterY(stage: Size, background: String, media: SceneMedia = SceneMedia.Bundled): Float? {
        val backdrop = media.backdrop(background)
        return backdrop.counterEdge?.let { StagePhoto(stage, backdrop).y(it) }
    }

    /**
     * Where the figure stands. `top` is the head-top line shared by every pose.
     * Behind the counter the frame ends at [counterY] (the rest is cropped);
     * otherwise it ends at the figure's feet. When the stage is tall enough
     * that the figure, held to 0.6 of the width, cannot reach down to the
     * counter from the usual head line, the head line moves down with her, so
     * she still stands on the edge instead of floating above it.
     */
    fun spriteFrame(stage: Size, counterY: Float, behindCounter: Boolean, pose: MascotPose): Rect {
        val top = stage.height * 0.04f
        val maxWidth = stage.width * 0.6f
        if (behindCounter) {
            val height = minOf(maxOf(1f, counterY - top), maxWidth * FIGURE_ASPECT * VISIBLE_SHARE)
            val width = minOf(maxWidth, height / VISIBLE_SHARE / FIGURE_ASPECT)
            return Rect((stage.width - width) / 2f, counterY - height, (stage.width + width) / 2f, counterY)
        }
        val room = maxOf(1f, stage.height - top - stage.height * 0.02f)
        val width = minOf(maxWidth, room / FIGURE_ASPECT)
        val height = width * FIGURE_ASPECT
        return Rect((stage.width - width) / 2f, top, (stage.width + width) / 2f, top + height)
    }

    /**
     * How much of the square image shows, from its top: down to the counter's
     * edge when she stands behind it (that is, everything below is cropped),
     * all of it otherwise.
     */
    fun cropHeight(canvas: Rect, counterY: Float?, behindCounter: Boolean): Float =
        if (behindCounter && counterY != null) (counterY - canvas.top).coerceIn(0f, canvas.height) else canvas.height

    /** The square image that puts [pose]'s head top on `frame.top` and its body in the middle of the frame. */
    fun canvas(pose: MascotPose, frame: Rect): Rect {
        val bounds = bounds(pose)
        val side = frame.width / WIDEST_POSE
        val left = frame.center.x - (bounds.left + bounds.right) / 2f * side
        val top = frame.top - bounds.top * side
        return Rect(left, top, left + side, top + side)
    }
}
