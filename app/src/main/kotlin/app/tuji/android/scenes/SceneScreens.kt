package app.tuji.android.scenes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuji.android.BuildConfig
import app.tuji.android.R
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiNavBar
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.LocalDay
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneDownloadLook
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.ScenePractice
import app.tuji.android.core.scenes.SceneProgressBook
import app.tuji.android.core.scenes.SceneRowMark
import app.tuji.android.core.scenes.SceneStatus
import app.tuji.android.core.scenes.canPractise
import app.tuji.android.core.scenes.download
import app.tuji.android.core.scenes.minutes
import app.tuji.android.core.scenes.practiceCount
import app.tuji.android.core.scenes.resumeNumber

// 場面練習 (tuji-ios `SceneListView`): every 場面, by name. Its photo waits
// until you are at the door. Up to six it is one plain list; past that it
// groups by where on the trip they happen, with tags that filter to one group.

@Composable
fun SceneListScreen(scenes: Scenes, destination: Destination, language: UiLanguage, isMember: Boolean, onBack: () -> Unit, onOpen: (SceneId) -> Unit) {
    val book by scenes.progress.book.collectAsState()
    val all by scenes.catalog.collectAsState()
    val downloads by scenes.downloads.collectAsState()
    val catalog = all.scenesIn(destination)
    val today = LocalDay.today()
    /** The group the tags filter to; null is 全部. */
    var filter by rememberSaveable { mutableStateOf<String?>(null) }

    @Composable
    fun rows(shown: List<PracticeScene>) = shown.forEach { scene ->
        val mark = SceneRowMark.of(
            ScenePractice.status(scene, book, today),
            resumesAt = scene.resumeNumber(book),
            isLocked = !scene.canPractise(isMember),
            download = scenes.library.download(scene, downloads),
        )
        SceneRow(scene, mark, language) { onOpen(scene.id) }
    }

    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        TujiNavBar(onLeading = onBack, leadingLabel = stringResource(R.string.scene_back))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(Modifier.padding(start = TujiSpace.S4, end = TujiSpace.S4, bottom = 12.dp)) {
                // What is approved before `npm run scenes -- publish` (tuji-web docs/SCENES_RELEASE.md).
                if (BuildConfig.DEBUG) scenes.library.catalogLabel(destination)?.let { Text(it, style = TujiType.label, color = TujiColor.Current) }
                Text(stringResource(R.string.scene_practice), style = TujiType.h2, color = TujiColor.Ink, modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.scene_list_lede), style = TujiType.bodySm, color = TujiColor.Ink2)
            }
            if (catalog.scenes.size > 6) {
                Tags(catalog.groups.map { it.id to it.title.resolved(language) }, filter) { filter = it }
                catalog.groups.filter { filter == null || it.id == filter }.forEachIndexed { index, group ->
                    Text(
                        group.title.resolved(language),
                        style = TujiType.label.copy(letterSpacing = 1.sp),
                        color = TujiColor.Ink2,
                        modifier = Modifier
                            // The tags already keep 12 of it clear under them.
                            .padding(start = TujiSpace.S4, top = if (index == 0) 20.dp else 32.dp, end = TujiSpace.S4, bottom = TujiSpace.S2)
                            .semantics { heading() },
                    )
                    rows(group.scenes)
                }
            } else {
                Column(Modifier.padding(top = 12.dp)) { rows(catalog.scenes) }
            }
            SceneOfflineNote(
                // 「不用網路」 holds only for what is on the phone.
                stringResource(if (SceneDownloadLook.everythingIsHere(catalog.scenes, isMember)) R.string.scene_offline else R.string.scene_offline_downloaded),
                Modifier.padding(TujiSpace.S4),
            )
        }
    }
}

/** 全部 and one tag per group: 36 high to look at, 44 to touch. The chosen one is filled. */
@Composable
private fun Tags(groups: List<Pair<String, String>>, chosen: String?, choose: (String?) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = TujiSpace.S4),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2),
    ) {
        Tag(stringResource(R.string.scene_all), chosen == null) { choose(null) }
        groups.forEach { (id, title) -> Tag(title, chosen == id) { choose(id) } }
    }
}

@Composable
private fun Tag(title: String, isChosen: Boolean, onClick: () -> Unit) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(isChosen) { if (isChosen) view.bringIntoView() }
    Box(
        Modifier.bringIntoViewRequester(view).height(44.dp).tujiClickable(onClick = onClick).semantics { if (isChosen) selected = true },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(36.dp)
                .background(if (isChosen) TujiColor.Ink else Color.Transparent, CircleShape)
                .border(1.dp, if (isChosen) Color.Transparent else TujiColor.Rule, CircleShape)
                .padding(horizontal = TujiSpace.S3),
            contentAlignment = Alignment.Center,
        ) {
            Text(title, style = TujiType.label, color = if (isChosen) TujiColor.Paper else TujiColor.Ink2)
        }
    }
}

@Composable
private fun SceneRow(scene: PracticeScene, mark: SceneRowMark, language: UiLanguage, onClick: () -> Unit) {
    val title = scene.title.resolved(language)
    val standing = markWords(mark) ?: stringResource(R.string.scene_count, scene.practiceCount)
    Column(Modifier.fillMaxWidth().tujiClickable(onClick = onClick).padding(horizontal = TujiSpace.S4)) {
        SceneRule()
        Row(
            Modifier
                .fillMaxWidth()
                .clearAndSetSemantics {
                    contentDescription = title
                    stateDescription = standing
                }
                .defaultMinSize(minHeight = 51.dp)
                .padding(vertical = TujiSpace.S2),
            horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = TujiType.bodyStrong.leading(22), color = TujiColor.Ink, modifier = Modifier.weight(1f))
            RowMark(mark)
        }
    }
}

/** In words, which TalkBack reads for the symbols too. */
@Composable
private fun markWords(mark: SceneRowMark): String? = when (mark) {
    SceneRowMark.Today -> stringResource(R.string.scene_review_today)
    is SceneRowMark.Resume -> stringResource(R.string.scene_at_question, mark.question)
    is SceneRowMark.Later -> reviewLabel(mark.due)
    SceneRowMark.Complete -> stringResource(R.string.scene_reviewed_all)
    SceneRowMark.Locked -> stringResource(R.string.scene_lifetime)
    SceneRowMark.Downloading -> stringResource(R.string.scene_downloading)
    SceneRowMark.NotHere -> stringResource(R.string.scene_not_downloaded)
    SceneRowMark.None -> null
}

@Composable
private fun RowMark(mark: SceneRowMark) {
    when (mark) {
        SceneRowMark.None -> Unit
        SceneRowMark.Locked -> TujiGlyph.Lock(size = 16.dp, tint = TujiColor.Ink2)
        SceneRowMark.NotHere -> TujiGlyph.DownloadLine(size = 16.dp, tint = TujiColor.Ink2)
        else -> {
            val isStanding = mark == SceneRowMark.Today || mark is SceneRowMark.Resume
            Text(
                markWords(mark).orEmpty(),
                style = (if (isStanding) TujiType.label else TujiType.headwordRuby(13.sp)).leading(18),
                color = if (isStanding) TujiColor.Ink else TujiColor.Ink2,
                maxLines = 1,
                softWrap = false,
                modifier = if (mark == SceneRowMark.Today) Modifier.background(TujiColor.Current).padding(horizontal = TujiSpace.S2, vertical = 2.dp) else Modifier,
            )
        }
    }
}

/** ✈ and what holds without a network, under the list and under a page. */
@Composable
internal fun SceneOfflineNote(words: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TujiSpace.S2)) {
        TujiGlyph.Airplane(size = 16.dp, tint = TujiColor.Ink2, modifier = Modifier.padding(top = 1.dp))
        Text(words, style = TujiType.headwordRuby(13.sp).leading(18), color = TujiColor.Ink2)
    }
}

// MARK: - Where a 場面 stands, in words

/** 今天's card says it in one line. */
@Composable
internal fun sceneStatusText(scene: PracticeScene, status: SceneStatus, book: SceneProgressBook): String = when (status) {
    SceneStatus.NotStarted -> stringResource(R.string.scene_count_minutes, scene.practiceCount, scene.minutes)
    is SceneStatus.InProgress -> stringResource(R.string.scene_at_question, scene.resumeNumber(book))
    is SceneStatus.ReviewDue -> stringResource(R.string.scene_review_today)
    is SceneStatus.ReviewLater -> reviewLabel(status.due)
    SceneStatus.Complete -> stringResource(R.string.scene_reviewed_all)
}

/** 明天複習, or in how many days. */
@Composable
internal fun reviewLabel(due: LocalDay): String {
    val days = LocalDay.today().daysUntil(due)
    return if (days <= 1) stringResource(R.string.scene_review_tomorrow) else stringResource(R.string.scene_review_in_days, days)
}

/** Truncating single-line text, for the cards. */
@Composable
internal fun OneLine(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) =
    Text(text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
