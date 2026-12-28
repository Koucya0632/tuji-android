package app.tuji.android.scenes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiMotion
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.GlossToken
import app.tuji.android.core.scenes.LocalDay
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneDownloadLook
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.ScenePractice
import app.tuji.android.core.scenes.SceneProgressBook
import app.tuji.android.core.scenes.SceneStatus
import app.tuji.android.core.scenes.StageLayout
import app.tuji.android.core.scenes.canPractise
import app.tuji.android.core.scenes.download
import app.tuji.android.core.scenes.minutes
import app.tuji.android.core.scenes.resumeNumber

// One 場面's page (tuji-ios `SceneDetailView`): its photo, one black box with
// the way in, then 進店前看一眼 on paper. Opening it fetches a downloaded
// 場面's clips and photos, on any network; until they are all here the lines
// open without sound and the button says how far it has got.

/** The bar beside the ←: 16 over it, 8 under. */
private val BAR = 68.dp

/** What is at the top as the words come up over the photo. */
private enum class Cover {
    Photo,

    /** The black box has reached the ←: the bar beside it closes. */
    Bar,

    /** The name has gone under it and comes back in the bar. */
    Name,
}

@Composable
fun SceneDetailScreen(
    scenes: Scenes,
    sceneId: SceneId,
    language: UiLanguage,
    isMember: Boolean,
    onBack: () -> Unit,
    onPractise: (routeId: String?) -> Unit,
    onUnlock: () -> Unit,
    relatedWords: (List<String>) -> List<SceneWord> = { emptyList() },
    onOpenWord: (String) -> Unit = {},
    /** 走一遍's row under the start button, or nothing; the host decides whether it is there. */
    walkRow: @Composable (PracticeScene, Modifier) -> Unit = { _, _ -> },
    online: Boolean = true,
) {
    val catalog by scenes.catalog.collectAsState()
    val downloads by scenes.downloads.collectAsState()
    val scene = catalog.scene(sceneId) ?: return
    // A locked 場面's lines are what 永久會員 buys; reached anyway, the page is its photo and its box.
    val canPractise = scene.canPractise(isMember)
    // Asked again when the network comes back.
    LaunchedEffect(sceneId, online, canPractise) { if (canPractise) scenes.library.open(sceneId, isMember) }
    val call = SceneDownloadLook.call(scenes.library.download(scene, downloads))
    val here = call == SceneDownloadLook.Call.Practise
    val book by scenes.progress.book.collectAsState()
    var glossed by remember { mutableStateOf<GlossToken?>(null) }
    DisposableEffect(Unit) { onDispose { scenes.stop() } }

    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    BoxWithConstraints(Modifier.fillMaxSize().background(TujiColor.Ink).padding(top = status)) {
        val page = maxHeight
        val density = LocalDensity.current
        var boxHeight by remember { mutableIntStateOf(0) }
        val doorPhoto = scene.stage?.doorPhoto?.takeIf { scenes.hasImage(it, scene.media) }
        // It leaves the box, the walk and the first words of the page in view,
        // and gives way when larger text makes the box taller. With no photo to
        // come there is only the bar.
        val photo = if (doorPhoto != null || (scene.stage != null && canPractise)) {
            maxOf(160.dp, minOf(page - 324.dp, page - with(density) { boxHeight.toDp() }))
        } else {
            BAR
        }
        val scroll = rememberScrollState()
        val cover by remember(photo, density) {
            derivedStateOf {
                val over = with(density) { scroll.value.toDp() } - (photo - BAR)
                if (over < 0.dp) Cover.Photo else if (over < 56.dp) Cover.Bar else Cover.Name
            }
        }

        if (doorPhoto != null) {
            StagePhoto(
                scenes,
                StagePlace(doorPhoto, scene.media, ClerkPose.Greet),
                StageLayout.door(scene.media.backdrop(doorPhoto), maxWidth.value, photo.value),
                language,
                Modifier.fillMaxWidth().height(photo),
            )
        } else {
            Box(Modifier.fillMaxWidth().height(photo).background(TujiColor.Paper3))
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Spacer(Modifier.height(photo))
            Door(
                scene, ScenePractice.status(scene, book, LocalDay.today()), book, language, call.takeIf { canPractise }, onPractise,
                onRetry = { scenes.library.open(sceneId, isMember) },
                onUnlock = onUnlock,
                modifier = Modifier.onSizeChanged { boxHeight = it.height },
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    // Tall enough that the box can always go wholly under the bar.
                    .heightIn(min = if (canPractise) page - BAR else maxOf(0.dp, page - photo - with(density) { boxHeight.toDp() }))
                    .background(TujiColor.Paper),
            ) {
                if (here) walkRow(scene, Modifier)
                if (canPractise) SceneLookList(scenes, scene, language, here, relatedWords, onOpenWord) { glossed = it }
            }
        }
        TopBar(scene.title.resolved(language), cover, onBack)
    }
    GlossSheet(glossed, language) { glossed = null }
}

@Composable
private fun TopBar(title: String, cover: Cover, onBack: () -> Unit) {
    val shown by animateFloatAsState(if (cover == Cover.Name) 1f else 0f, TujiMotion.ease(TujiMotion.D1), label = "title")
    Row(
        Modifier
            .fillMaxWidth()
            .height(BAR)
            .then(if (cover == Cover.Photo) Modifier else Modifier.background(TujiColor.Ink))
            .semantics {
                isTraversalGroup = true
                traversalIndex = -1f
            }
            .padding(start = TujiSpace.S4, top = TujiSpace.S3, end = TujiSpace.S4, bottom = TujiSpace.S2),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StageCornerButton(stringResource(R.string.scene_back), onBack) { size, color -> TujiGlyph.ArrowLeft(size = size, tint = color) }
        Text(
            title,
            style = TujiType.h3.leading(24),
            color = TujiColor.Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alpha(shown).then(if (cover == Cover.Name) Modifier else Modifier.clearAndSetSemantics {}),
        )
    }
}

// MARK: - The box

/** Its name, one line on where you are with it, and the way in. `call` is null for a 場面 this account may not practise. */
@Composable
private fun Door(
    scene: PracticeScene,
    status: SceneStatus,
    book: SceneProgressBook,
    language: UiLanguage,
    call: SceneDownloadLook.Call?,
    onPractise: (routeId: String?) -> Unit,
    onRetry: () -> Unit,
    onUnlock: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth().background(TujiColor.Ink).padding(start = TujiSpace.S4, top = 20.dp, end = TujiSpace.S4, bottom = TujiSpace.S4)) {
        Text(scene.title.resolved(language), style = TujiType.headword(30.sp).leading(40), color = TujiColor.Paper, modifier = Modifier.semantics { heading() })
        Row(
            Modifier.closerBy(4.dp).padding(bottom = 6.dp).defaultMinSize(minHeight = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(standing(scene, status, book, language, isLocked = call == null), style = TujiType.bodySm.leading(20), color = TujiColor.Paper3, modifier = Modifier.weight(1f))
            // The trips practised only when chosen, once the usual one is under way.
            if (call == SceneDownloadLook.Call.Practise && status != SceneStatus.NotStarted) OtherTrips(scene, language, onPractise)
        }
        when (call) {
            null -> WayIn(stringResource(R.string.scene_see_lifetime), onClick = onUnlock)
            SceneDownloadLook.Call.Practise -> when (status) {
                SceneStatus.NotStarted -> WayIn(stringResource(R.string.scene_start), stringResource(R.string.scene_about_minutes, scene.minutes)) { onPractise(null) }
                is SceneStatus.InProgress -> WayIn(stringResource(R.string.scene_continue), stringResource(R.string.scene_question_n, scene.resumeNumber(book))) { onPractise(null) }
                is SceneStatus.ReviewDue -> WayIn(stringResource(R.string.scene_start_review), stringResource(R.string.scene_count, status.count)) { onPractise(null) }
                is SceneStatus.ReviewLater, SceneStatus.Complete -> WayIn(stringResource(R.string.scene_again), hasArrow = true) { onPractise(null) }
            }
            is SceneDownloadLook.Call.Busy ->
                WayIn(if (call.percent > 0) stringResource(R.string.scene_downloading_percent, call.percent) else stringResource(R.string.scene_downloading))
            SceneDownloadLook.Call.Retry -> WayIn(stringResource(R.string.scene_download_retry), onClick = onRetry)
            SceneDownloadLook.Call.Offline -> WayIn(stringResource(R.string.scene_download_offline))
        }
    }
}

/** Up over the empty foot of the line above: the row is as high as the button in it. */
private fun Modifier.closerBy(space: Dp) = layout { measurable, constraints ->
    val row = measurable.measure(constraints)
    val up = space.roundToPx()
    layout(row.width, row.height - up) { row.place(0, -up) }
}

@Composable
private fun standing(scene: PracticeScene, status: SceneStatus, book: SceneProgressBook, language: UiLanguage, isLocked: Boolean): String = when {
    isLocked -> stringResource(R.string.scene_needs_lifetime)
    status == SceneStatus.NotStarted -> scene.summary.resolved(language)
    else -> sceneStatusText(scene, status, book)
}

@Composable
private fun OtherTrips(scene: PracticeScene, language: UiLanguage, onPractise: (routeId: String?) -> Unit) {
    val trips = scene.stage?.routes?.filter { it.isOptional }.orEmpty()
    Column(horizontalAlignment = Alignment.End) {
        trips.forEach { trip ->
            val title = trip.title.resolved(language)
            val label = stringResource(R.string.scene_other_trip, title)
            Row(
                Modifier.defaultMinSize(minHeight = 44.dp).tujiClickable { onPractise(trip.id) }.semantics { contentDescription = label },
                horizontalArrangement = Arrangement.spacedBy(TujiSpace.S1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (trips.size == 1) stringResource(R.string.scene_other) else title,
                    style = TujiType.bodySmStrong.leading(20),
                    color = TujiColor.Paper,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                TujiGlyph.ChevronUp(size = 14.dp, tint = TujiColor.Paper, modifier = Modifier.rotate(90f))
            }
        }
    }
}

/** The one yellow thing on the page. Without an `onClick` it only says why there is no way in yet. */
@Composable
private fun WayIn(title: String, trailing: String? = null, hasArrow: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (onClick == null) 0.6f else 1f)
            .background(TujiColor.Current)
            .then(if (onClick != null) Modifier.tujiClickable(onClick = onClick) else Modifier)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 20.dp, vertical = TujiSpace.S2),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = TujiType.h3.leading(24), color = TujiColor.Ink, modifier = Modifier.weight(1f))
        trailing?.let { Text(it, style = TujiType.bodySmStrong.leading(20), color = TujiColor.Ink) }
        if (hasArrow) TujiGlyph.ArrowRight(size = 20.dp)
    }
}
