package app.tuji.android.scenes

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiMotion
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.rememberReduceMotion
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.StageLayout

// The screen a visit happens on (tuji-ios `StageScreen`): one photo, what lies
// on the counter in front of the traveller, and every word in one black box
// under it.
//
// The box keeps room for its usual rows through the whole visit, so the photo
// has one place from the door to the goodbye. When a moment needs more words
// the box grows up over the photo; it never pushes it.

private enum class StageSlot { Ruler, Words, Counter, Photo, Tab, Corners }

/** How tall the thing on the counter is, without what is fading away there. Written and read within one measure. */
private class Lying(var height: Int = 0)

/** The words have had to scroll: the box has no room to keep for what is not on show. */
internal val LocalStageIsCrowded = compositionLocalOf { false }

@Composable
internal fun <C> StageScreen(
    scenes: Scenes,
    /** Null on a 場面 with no photo. */
    place: StagePlace?,
    language: UiLanguage,
    /** What the traveller is here to do. The box keeps room for it. */
    intent: String,
    /** Who is speaking, on the tab over the box. */
    tab: String?,
    /** How far along the visit is, for the corner. */
    count: String?,
    closeLabel: String,
    onClose: () -> Unit,
    /** What lies on the counter, with everything `counter` draws of it: the last one is still drawn while it fades. */
    onCounter: C,
    /** The same for as long as it is the same thing lying there. */
    kind: (C) -> Any,
    counter: @Composable (C) -> Unit,
    /** What the words are about. New ones are read from their top. */
    moment: Any?,
    modifier: Modifier = Modifier,
    words: @Composable ColumnScope.() -> Unit,
) {
    val window = LocalWindowInfo.current.containerSize
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val isShort = with(LocalDensity.current) { StageLayout.Screen(window.width.toDp().value, window.height.toDp().value, 0f) }.isShort
    // On its side a phone has no room under the photo: the words stand beside it.
    val isWide = window.width > window.height
    val corners = if (isShort) 12.dp else TujiSpace.S3
    val scroll = remember(moment) { ScrollState(0) }
    val lying = remember { Lying() }
    var isCrowded by remember(window) { mutableStateOf(false) }
    val reduceMotion = rememberReduceMotion()

    CompositionLocalProvider(LocalStageIsShort provides isShort, LocalStageIsCrowded provides isCrowded) {
        SubcomposeLayout(modifier.tallAsWindow(window.height).background(TujiColor.Ink).semantics { isTraversalGroup = true }) { constraints ->
            val top = insets.getTop(this)
            val bottom = constraints.maxHeight - insets.getBottom(this)
            val left = insets.getLeft(this, layoutDirection)
            val right = insets.getRight(this, layoutDirection)
            val wordsWidth = if (isWide) constraints.maxWidth / 2 else constraints.maxWidth
            val beside = if (isWide) wordsWidth else 0
            val underCorners = top + (corners + 44.dp + 12.dp).roundToPx()

            val inBox = Modifier
                .fillMaxWidth()
                .padding(
                    start = TujiSpace.S4 + left.toDp(),
                    top = if (isShort) TujiSpace.S3 else TujiSpace.S4,
                    end = TujiSpace.S4 + if (isWide) 0.dp else right.toDp(),
                    // A phone with no handle at its foot still wants air under the words.
                    bottom = maxOf(0.dp, TujiSpace.S3 - (constraints.maxHeight - bottom).toDp()),
                )
            // Past this the words scroll, and the counter keeps the rest.
            val most = if (isWide) bottom - underCorners - 15.dp.roundToPx() else ((bottom - top) * 0.55f).toInt()
            val resting = if (isWide) {
                most
            } else {
                subcompose(StageSlot.Ruler) { Column(inBox) { StageRows(saying = {}, doing = {}) { StagePremise(intent) } } }
                    .single().measure(Constraints.fixedWidth(wordsWidth)).height.coerceAtMost(most)
            }
            val written = subcompose(StageSlot.Words) {
                Column(
                    Modifier
                        .background(TujiColor.Ink)
                        // The words come before what they are about.
                        .semantics {
                            isTraversalGroup = true
                            traversalIndex = -1f
                        }
                        // Its upper edge moves; the words, and what to press, are where they belong at once.
                        .then(if (reduceMotion) Modifier else Modifier.animateContentSize(TujiMotion.ease(TujiMotion.D2), Alignment.BottomStart))
                        .verticalScroll(scroll)
                        .then(inBox),
                    content = words,
                )
            }.single()
            if (written.minIntrinsicHeight(wordsWidth) > most) isCrowded = true
            val box = written.measure(Constraints(wordsWidth, wordsWidth, resting, most))
            val boxTop = bottom - box.height

            val counterEnd = (if (isWide) bottom else boxTop) - (if (isShort) 23.dp else 27.dp).roundToPx()
            val counterRoom = counterEnd - if (isWide) top + 12.dp.roundToPx() else underCorners
            val across = constraints.maxWidth - beside
            val onIt = subcompose(StageSlot.Counter) {
                Counter(
                    onCounter,
                    kind,
                    lying,
                    Modifier.padding(start = TujiSpace.S4 + if (isWide) 0.dp else left.toDp(), end = TujiSpace.S4 + right.toDp()),
                    counter,
                )
            }.single().measure(Constraints(across, across, 0, maxOf(0, counterRoom)))

            val photo = place?.let {
                val shown = (if (isWide) bottom else bottom - resting) - top
                val screen = StageLayout.Screen(across.toDp().value, constraints.maxHeight.toDp().value, top.toDp().value)
                val layout = StageLayout.counter(it.media.backdrop(it.name), screen, words = (constraints.maxHeight - top - shown).toDp().value)
                // She points at a machine only with her whole paw in sight, or none of it.
                val isSplit = lying.height > 0 && layout.splitsPaw((counterEnd - lying.height - top).toDp().value)
                val pose = if (it.pose == ClerkPose.Point && isSplit) ClerkPose.Listen else it.pose
                subcompose(StageSlot.Photo) { StagePhoto(scenes, it.copy(pose = pose), layout, language, Modifier.semantics { traversalIndex = 1f }) }
                    .single().measure(Constraints.fixed(across, maxOf(0, shown)))
            }
            val speaker = tab?.let {
                subcompose(StageSlot.Tab) { StageTab(it) }.single().measure(Constraints(maxWidth = wordsWidth))
            }
            val buttons = subcompose(StageSlot.Corners) {
                Corners(count, closeLabel, onClose, Modifier.padding(start = TujiSpace.S4 + left.toDp(), end = TujiSpace.S4 + if (isWide) 0.dp else right.toDp()))
            }.single().measure(Constraints.fixedWidth(wordsWidth))

            layout(constraints.maxWidth, constraints.maxHeight) {
                photo?.place(beside, top)
                onIt.place(beside, counterEnd - onIt.height)
                box.place(0, boxTop)
                // Centred on the box's edge, half of it on the photo.
                speaker?.place(left + TujiSpace.S4.roundToPx(), boxTop - speaker.height / 2)
                buttons.place(0, top + corners.roundToPx())
            }
        }
    }
}

/**
 * As tall as the window, whatever room the shell leaves it: the tab bar goes
 * and comes back over its foot, and nothing on it moves.
 */
private fun Modifier.tallAsWindow(window: Int) = layout { measurable, constraints ->
    val page = measurable.measure(Constraints.fixed(constraints.maxWidth, maxOf(window, constraints.maxHeight)))
    layout(constraints.maxWidth, constraints.maxHeight) { page.place(0, 0) }
}

/** The next thing is laid down as the last is taken away, both standing on the same edge. */
@Composable
private fun <C> Counter(onCounter: C, kind: (C) -> Any, lying: Lying, modifier: Modifier, content: @Composable (C) -> Unit) {
    val reduceMotion = rememberReduceMotion()
    val rise = with(LocalDensity.current) { 20.dp.roundToPx() }
    AnimatedContent(
        onCounter,
        modifier.fillMaxWidth().semantics { isTraversalGroup = true },
        transitionSpec = {
            if (reduceMotion) {
                EnterTransition.None togetherWith ExitTransition.None using null
            } else {
                fadeIn(TujiMotion.ease(TujiMotion.D2)) + slideInVertically(TujiMotion.ease(TujiMotion.D2)) { rise } togetherWith
                    fadeOut(TujiMotion.ease(TujiMotion.D2)) using null
            }
        },
        contentAlignment = Alignment.BottomCenter,
        contentKey = kind,
        label = "counter",
    ) { shown ->
        val isHere = kind(shown) == kind(onCounter)
        Box(
            Modifier.layout { measurable, constraints ->
                val it = measurable.measure(constraints)
                if (isHere) lying.height = it.height
                layout(it.width, it.height) { it.place(0, 0) }
            },
        ) { content(shown) }
    }
}

@Composable
private fun StageTab(speaker: String) {
    Box(
        Modifier.background(TujiColor.Paper).semantics { traversalIndex = -1.5f }.defaultMinSize(minHeight = 30.dp).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(speaker, style = TujiType.label.leading(18), color = TujiColor.Ink, maxLines = 1)
    }
}

@Composable
private fun Corners(count: String?, closeLabel: String, onClose: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().semantics {
            isTraversalGroup = true
            traversalIndex = -2f
        },
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        StageCornerButton(closeLabel, onClose) { size, color -> TujiGlyph.Close(size = size, tint = color) }
        if (count != null) {
            Box(Modifier.background(TujiColor.Ink).defaultMinSize(minHeight = 44.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(count, style = TujiType.label.leading(18).copy(fontFeatureSettings = "tnum"), color = TujiColor.Paper)
            }
        }
    }
}
