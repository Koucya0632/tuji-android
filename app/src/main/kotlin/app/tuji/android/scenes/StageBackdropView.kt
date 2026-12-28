package app.tuji.android.scenes

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.StageBackdrop
import coil3.compose.AsyncImage

/**
 * How a 2:3 photo sits in a box: scaled to fill, then shifted so its focus
 * point is as near the middle as the photo's edges allow. Pure, so 走一遍 can
 * turn a fraction of the photo (a counter edge) into a position in the box.
 */
internal class StageBackdropFit(box: Size, backdrop: StageBackdrop) {
    private val scale = maxOf(box.width / 2f, box.height / 3f)
    val width = 2f * scale
    val height = 3f * scale
    val left = place(box.width, width, backdrop.focusX)
    val top = place(box.height, height, backdrop.focusY)

    /** A fraction of the photo's height, as a y in the box. */
    fun y(fraction: Float) = top + fraction * height

    private fun place(length: Float, drawn: Float, focus: Float) = minOf(0f, maxOf(length - drawn, length / 2 - focus * drawn))
}

/** The photo 走一遍 happens in, filling the space above the answers. */
@Composable
internal fun StageBackdropView(scenes: Scenes, background: String, media: SceneMedia, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.clipToBounds()) {
        val fit = StageBackdropFit(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), media.backdrop(background))
        with(LocalDensity.current) {
            AsyncImage(
                model = scenes.imageUri(background, media),
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .offset(fit.left.toDp(), fit.top.toDp())
                    .size(fit.width.toDp(), fit.height.toDp()),
            )
        }
    }
}
