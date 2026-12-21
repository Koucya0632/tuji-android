package app.tuji.android.atlas

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tuji.android.R
import app.tuji.android.core.design.TujiPageLoading
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.model.ClipPlaying
import app.tuji.android.core.model.LearningDirection
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.WordInsights
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.network.AtlasRepository
import app.tuji.android.core.network.CatalogReading

/**
 * One word's full entry, for a surface that is not its page — the pulled-up
 * half of a study sheet.
 *
 * It borrows [WordDetailViewModel] rather than fetching for itself, because
 * that model already knows the one thing worth not re-deriving: a 自製 card
 * comes from the atlas route and a catalogue word from the catalogue one.
 *
 * **Loaded when it is asked for, not before.** The caller composes this only
 * once the sheet has begun to open, so a reader who never drags never pays for
 * the request — which is the same bargain the study queue makes by not
 * carrying 詞塊 for a hundred cards to serve the one that gets opened.
 */
@Composable
internal fun WordDetailPanel(
    wordId: String,
    catalog: CatalogReading,
    atlas: AtlasRepository,
    audio: ClipPlaying,
    speech: WordSpeaking?,
    direction: LearningDirection,
    uiLang: String,
    accent: String,
    showChinese: Boolean,
    session: TargetLanguage,
    online: () -> Boolean = { true },
    /**
     * 容易混淆 and the rest, as on the word page — but with no links and no way
     * through a lock: either would take the reader out of the session.
     */
    insights: WordInsights? = null,
    modifier: Modifier = Modifier,
) {
    val currentAccent = rememberUpdatedState(accent)
    val vm = remember(wordId, direction, uiLang) {
        WordDetailViewModel(
            catalog = catalog,
            atlas = atlas,
            audio = audio,
            direction = direction,
            uiLang = uiLang,
            accent = accent,
            speech = speech,
            currentAccent = { currentAccent.value },
            online = online,
        ).also { it.load(wordId) }
    }
    val playback = remember(vm) { vm.newPlayback() }
    DisposableEffect(playback) { playback.activate(); onDispose { playback.close() } }
    val state by vm.state.collectAsStateWithLifecycle()

    when (val s = state) {
        // Wraps its content and does **not** scroll: the sheet above it is one
        // scrolling column holding the summary and this, so that the word rides
        // up with the drag rather than staying pinned while the entry slides in
        // over it. A scroller here would be a second one inside that one.
        is WordDetailViewModel.State.Loaded -> Column(
            modifier
                .fillMaxWidth()
                .padding(horizontal = TujiSpace.S4),
        ) {
            WordDetailSections(
                word = s.word,
                uiLang = uiLang,
                showChinese = showChinese,
                session = session,
                speech = speech,
                accent = accent,
                examplePlayer = vm,
                playback = playback,
                playingExample = s.playingExample,
                modifier = Modifier.fillMaxWidth(),
            )
            if (s.audioFailed) androidx.compose.material3.Text(stringResource(R.string.word_audio_failed))
            WordInsightsSection(
                insights = insights,
                onOpenWord = null,
                canOpen = { false },
                onLocked = null,
                modifier = Modifier.padding(top = TujiSpace.S4),
            )
        }
        // A failure shows nothing rather than an error: the sheet's own summary
        // is still there above it, and the rating below it still works. This
        // half is extra reading, and extra reading that did not arrive is not
        // an error worth interrupting a session for.
        else -> TujiPageLoading(
            // A bounded height, because this now sits in a scrolling column:
            // `fillMaxSize` inside one asks for infinity and is what a crash in
            // measurement looks like before it gets there.
            modifier = modifier.fillMaxWidth().height(LOADING_HEIGHT),
            label = stringResource(R.string.atlas_loading),
        )
    }
}

/** Enough to read as "something is coming", not as a blank half-screen. */
private val LOADING_HEIGHT = 160.dp
