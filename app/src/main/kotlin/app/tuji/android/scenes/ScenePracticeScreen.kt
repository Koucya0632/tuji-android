package app.tuji.android.scenes

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.ScenePracticeSession.Phase

/**
 * 場面練習 itself: one 問句 at a time, then the 完成頁. The screen renders
 * `ScenePracticeSession.phase`; every decision about what comes next is in the
 * session.
 */
@Composable
fun ScenePracticeScreen(
    scenes: Scenes,
    sceneId: SceneId,
    routeId: String?,
    language: UiLanguage,
    isMember: Boolean,
    /** ✕ and 完成 both go back to where the practice was opened from. */
    onClose: () -> Unit,
    onUnlock: () -> Unit,
    relatedWords: (List<String>) -> List<SceneWord> = { emptyList() },
    onOpenWord: (String) -> Unit = {},
    /** 走一遍's row for the 完成頁, or nothing; the host decides whether it is there. */
    walkRow: @Composable (PracticeScene, Modifier) -> Unit = { _, _ -> },
) {
    // A page opened over this one and closed again, 永久會員 from the 完成頁 for
    // one, leaves the pass as it was, finished or not.
    var isBack by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { isBack = true }
    // The catalogue is read once, to start (or find) the pass; from then on the
    // pass's own 場面 is the one on screen, whatever arrives meanwhile.
    var pass by remember(sceneId, routeId) {
        mutableStateOf(
            scenes.sessions.current?.takeIf { isBack && it.scene.id == sceneId }
                ?: scenes.catalog.value.scene(sceneId)?.takeIf { it.media.isReady }?.let { scenes.sessions.session(it, routeId) },
        )
    }
    val session = pass
    if (session == null) {
        // Not on the phone (yet): back to its page, which says why.
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val phase by session.phase.collectAsState()
    DisposableEffect(Unit) { onDispose { scenes.stop() } }
    val close = {
        scenes.sessions.end()
        onClose()
    }
    BackHandler(onBack = close)

    val now = phase
    if (now is Phase.Practising && session.scene.stageStep(session.scene.questions[session.steps[now.step].questionIndex].id) == null) {
        PlainPractice(scenes, session, now, language, relatedWords(session.scene.questions[session.steps[now.step].questionIndex].wordIds), onOpenWord, close)
    } else {
        StagedPractice(
            scenes = scenes,
            session = session,
            phase = now,
            language = language,
            isMember = isMember,
            relatedWords = relatedWords,
            onOpenWord = onOpenWord,
            onRetry = { summary -> scenes.sessions.retry(summary)?.let { pass = it } },
            onClose = close,
            onUnlock = onUnlock,
            walkRow = walkRow,
        )
    }
}
