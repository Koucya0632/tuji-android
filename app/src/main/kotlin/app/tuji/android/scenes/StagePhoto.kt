package app.tuji.android.scenes

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiMotion
import app.tuji.android.core.design.rememberReduceMotion
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.StageLayout
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.size.Size

// A place, Moira behind its counter and what stands on it, drawn where
// [StageLayout] puts them (tuji-ios `StagePhoto`). One photo from the page at
// the door to the goodbye.

/** A place, and what is going on in it. */
internal data class StagePlace(
    /** The photo's asset name. */
    val name: String,
    val media: SceneMedia,
    /** Nobody is drawn where there is no counter to stand behind. */
    val pose: ClerkPose,
    /** On the counter, each in the photo's next place for one. */
    val props: List<String> = emptyList(),
    /** Those of them not to be seen now: taken away, or out of the way of what the traveller picks from. They keep their places. */
    val away: Set<String> = emptySet(),
)

@Composable
internal fun StagePhoto(scenes: Scenes, place: StagePlace, layout: StageLayout, language: UiLanguage, modifier: Modifier = Modifier) {
    val backdrop = place.media.backdrop(place.name)
    val photo = layout.photo
    val whole = Modifier
        .wrapContentSize(Alignment.TopStart, unbounded = true)
        .offset(photo.left.dp, photo.top.dp)
        .size(photo.width.dp, photo.height.dp)
    Box(modifier.clipToBounds()) {
        StagePicture(scenes, place, whole)
        layout.figure?.let { figure ->
            StageClerkFigure(place.pose, figure)
            // What stands between her and the camera.
            if (backdrop.front.isNotEmpty()) StagePicture(scenes, place, whole.clip(remember(backdrop) { stageOutline(backdrop.front) }))
        }
        val width = backdrop.propWidth * photo.width
        // What is there from the start just stands there. Anything later is handed over.
        var isLaid by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { isLaid = true }
        place.props.forEachIndexed { index, name ->
            val (x, y) = backdrop.spots.getOrNull(minOf(index, backdrop.spots.lastIndex)) ?: (0.5f to 0.8f)
            key(name) {
                StageProp(scenes.imageUri(name, place.media), propName(name, place.media, language), name in place.away, isLaid, layout.x(x), layout.y(y), width)
            }
        }
    }
}

/** The photo, decoded once at its own size: whatever draws it next finds it ready. */
private fun photoRequest(context: Context, uri: String) = ImageRequest.Builder(context).data(uri).size(Size.ORIGINAL).build()

/** Have a visit's photos ready, so walking to the next place shows no gap between them. */
@Composable
internal fun ReadyPhotos(scenes: Scenes, names: List<String>, media: SceneMedia) {
    val context = LocalContext.current
    LaunchedEffect(names) { names.forEach { context.imageLoader.enqueue(photoRequest(context, scenes.imageUri(it, media))) } }
}

@Composable
private fun StagePicture(scenes: Scenes, place: StagePlace, modifier: Modifier) {
    val context = LocalContext.current
    val uri = scenes.imageUri(place.name, place.media)
    AsyncImage(
        model = remember(uri) { photoRequest(context, uri) },
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = modifier,
    )
}

/** Something on the counter, its middle at (`x`, `y`). It is handed across the counter, and taken back over it. */
@Composable
private fun StageProp(uri: String, name: String, isAway: Boolean, isHandedOver: Boolean, x: Float, y: Float, width: Float) {
    val reduceMotion = rememberReduceMotion()
    val shown = remember { Animatable(if (isAway || isHandedOver) 0f else 1f) }
    LaunchedEffect(isAway) {
        val target = if (isAway) 0f else 1f
        TujiMotion.ease<Float>(TujiMotion.D2, reduceMotion)?.let { shown.animateTo(target, it) } ?: shown.snapTo(target)
    }
    AsyncImage(
        model = uri,
        contentDescription = name.takeUnless { isAway },
        modifier = Modifier
            .centredAt(x.dp, y.dp)
            .width(width.dp)
            .graphicsLayer {
                alpha = shown.value
                scaleX = 0.6f + 0.4f * shown.value
                scaleY = scaleX
                translationY = (shown.value - 1f) * size.width * 0.5f
            },
    )
}

/** Its middle at (`x`, `y`), as large as it turns out to be. */
private fun Modifier.centredAt(x: Dp, y: Dp) = layout { measurable, _ ->
    val it = measurable.measure(Constraints())
    layout(0, 0) { it.place(x.roundToPx() - it.width / 2, y.roundToPx() - it.height / 2) }
}

/** What TalkBack reads for a prop on the counter. */
@Composable
private fun propName(asset: String, media: SceneMedia, language: UiLanguage): String =
    media.labels[asset]?.resolved(language) ?: stringResource(PROPS[asset] ?: R.string.scene_prop)

private val PROPS = mapOf(
    "prop-bento" to R.string.scene_prop_bento,
    "prop-utensils" to R.string.scene_prop_utensils,
    "prop-bag" to R.string.scene_prop_bag,
    "prop-loyalty-card" to R.string.scene_prop_loyalty_card,
    "prop-credit-card" to R.string.scene_prop_credit_card,
    "prop-receipt" to R.string.scene_prop_receipt,
    "prop-menu" to R.string.scene_prop_menu,
    "prop-bill" to R.string.scene_prop_bill,
)

/** The black square in the corner of a photo: ← or ✕. */
@Composable
internal fun StageCornerButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, glyph: @Composable (Dp, Color) -> Unit) {
    Box(
        modifier.size(44.dp).background(TujiColor.Ink).tujiClickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { glyph(17.dp, TujiColor.Paper) }
}
