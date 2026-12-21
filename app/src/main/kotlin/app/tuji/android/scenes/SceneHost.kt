package app.tuji.android.scenes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.tuji.android.R
import app.tuji.android.core.design.TujiButton
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiNavBar
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.scenes.SceneCacheState
import app.tuji.android.core.scenes.SceneCatalog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tuji.android.AccountRoute
import app.tuji.android.AppRoute
import app.tuji.android.SceneRoute
import app.tuji.android.SceneWalkOpen
import app.tuji.android.ShellContext
import app.tuji.android.core.model.MembershipTier
import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.destination
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.canPractise
import app.tuji.android.scenewalk.MoiraVoice
import app.tuji.android.scenewalk.SceneWalkModel
import app.tuji.android.scenewalk.SceneWalkScreen
import app.tuji.android.scenewalk.SceneWalkSceneResolver
import app.tuji.android.scenewalk.SceneWalkSlot

/** Do not resolve a saved route or its entitlement against an unverified cache. */
@Composable
internal fun SceneCacheStatus(state: SceneCacheState, onBack: () -> Unit, onRetry: () -> Unit): Boolean {
    if (state == SceneCacheState.Ready) return true
    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        TujiNavBar(onLeading = onBack, leadingLabel = stringResource(R.string.scene_back))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(TujiSpace.S4)) {
            Text(stringResource(if (state == SceneCacheState.Loading) R.string.study_loading else R.string.load_failed))
            if (state == SceneCacheState.Failed) {
                TujiButton(text = stringResource(R.string.retry), onClick = onRetry, modifier = Modifier.padding(top = TujiSpace.S4))
            }
        }
    }
    return false
}

/** 場面練習's pages, and 走一遍. */
@Composable
fun SceneHost(route: SceneRoute, shell: ShellContext) {
    SceneHost(route, shell, shell.app.scenes)
}

@Composable
internal fun SceneHost(route: SceneRoute, shell: ShellContext, scenes: Scenes) {
    val page = shell.from(route)
    val cacheState by scenes.library.cacheState.collectAsState()
    if (!SceneCacheStatus(cacheState, page::pop, scenes.library::retryCacheLoad)) return
    // A restored or delayed route may be composed before its scene arrives.
    // Recheck access when the catalogue changes, before composing the page.
    val catalog by scenes.catalog.collectAsState()
    when (route) {
        SceneRoute.All -> SceneListScreen(
            scenes = scenes,
            destination = shell.direction.destination,
            language = shell.uiLanguage,
            isMember = shell.sceneMember,
            onBack = page::pop,
            onOpen = { shell.openScene(it, scenes) { route -> page.push(route) } },
        )

        is SceneRoute.Detail -> if (shell.sceneLocked(SceneId(route.sceneId), catalog)) {
            ToMembership(route, shell)
        } else if (shell.sceneMember || shell.sceneIsFree(SceneId(route.sceneId), catalog)) SceneDetailScreen(
            scenes = scenes,
            sceneId = SceneId(route.sceneId),
            language = shell.uiLanguage,
            isMember = shell.sceneMember,
            onBack = page::pop,
            online = shell.isOnline(),
            ownerId = shell.ownerId,
            onPractise = { routeId -> page.push(SceneRoute.Practice(route.sceneId, routeId)) },
            onUnlock = shell::openMembership,
            relatedWords = { ids -> shell.sceneWords(SceneId(route.sceneId), ids) },
            onOpenWord = { page.openWord(it, fromScene = route.sceneId) },
            walkRow = { scene, modifier ->
                SceneWalkSlot(shell, scene, SceneWalkEntry.Detail, modifier = modifier, onOpen = {
                    page.push(SceneRoute.Walk(SceneWalkOpen.Scene(route.sceneId, SceneWalkEntry.Detail)))
                })
            },
        )

        is SceneRoute.Practice -> if (shell.sceneLocked(SceneId(route.sceneId), catalog)) {
            ToMembership(route, shell)
        } else if (shell.sceneMember || shell.sceneIsFree(SceneId(route.sceneId), catalog)) ScenePracticeScreen(
            scenes = scenes,
            sceneId = SceneId(route.sceneId),
            routeId = route.routeId,
            ownerId = shell.ownerId,
            language = shell.uiLanguage,
            isMember = shell.sceneMember,
            onClose = page::pop,
            onDone = { page.move { select(AppRoute.Today) } },
            onUnlock = shell::openMembership,
            relatedWords = { ids -> shell.sceneWords(SceneId(route.sceneId), ids) },
            onOpenWord = { page.openWord(it, fromScene = route.sceneId) },
            walkRow = { scene, modifier ->
                SceneWalkSlot(shell, scene, SceneWalkEntry.Done, modifier = modifier, onOpen = {
                    // The walk takes the practice's place, so back goes to the 場面頁 —
                    // put under it when the practice was not opened from there (the tour).
                    page.replace(
                        SceneRoute.Walk(SceneWalkOpen.Scene(route.sceneId, SceneWalkEntry.Done)),
                        below = SceneRoute.Detail(route.sceneId),
                    )
                })
            },
        )

        is SceneRoute.Walk -> {
            val app = shell.app
            val walkScope = rememberCoroutineScope()
            val voice = remember(route, shell.ownerId, shell.sceneMember) { MoiraVoice(app.speech.owned()) }
            val model = remember(route, shell.ownerId, shell.sceneMember) {
                SceneWalkModel(
                    open = route.open,
                    repository = app.sceneWalk,
                    speaker = voice,
                    // Read at call time, not captured: the interface language can change under an open page.
                    uiLanguage = { app.settingsStore.current.value.language.wire },
                    scope = walkScope,
                    resolveScene = { id -> SceneWalkSceneResolver.resolve(id, scenes.catalog,
                        request = { scenes.library.open(it, shell.sceneMember) },
                        allowed = { it.canPractise(shell.sceneMember) }) },
                    // Points went: every kept 助手 balance is behind, the walk rows' included.
                    balanceChanged = app.assistantCaches::balanceChanged,
                )
            }
            SceneWalkScreen(model, voice, shell.uiLanguage, onClose = page::pop)
        }
    }
}

/** This device's 場面 progress is per account: switched as the account is. */
@Composable
fun SceneProgressAccount(shell: ShellContext) {
    val owner = shell.ownerId
    LaunchedEffect(owner) {
        shell.app.scenes.sessions.switchOwner(owner)
    }
}

/** Whether the learner's 地區 has any 場面: a downloaded one counts the moment it arrives. */
@Composable
private fun ShellContext.hasScenes(): Boolean {
    val catalog by app.scenes.catalog.collectAsState()
    return !catalog.scenesIn(direction.destination).isEmpty
}

/** Whether the phone is online, as 場面 pages need it: unknown counts as online. */
@Composable
private fun ShellContext.isOnline(): Boolean {
    val online by app.connectivity.online.collectAsStateWithLifecycle()
    return online != false
}

/** 今天's scene card; null for a 地區 with no 場面. */
@Composable
fun sceneTodayCard(shell: ShellContext): (@Composable (Modifier) -> Unit)? =
    if (!shell.hasScenes()) {
        null
    } else {
        { modifier ->
            SceneTodayCard(
                scenes = shell.app.scenes,
                destination = shell.direction.destination,
                language = shell.uiLanguage,
                isMember = shell.sceneMember,
                onOpenList = { shell.push(SceneRoute.All) },
                onOpen = { shell.openScene(it, push = shell::push) },
                modifier = modifier,
                online = shell.isOnline(),
            )
        }
    }

/** A theme page's 場面 row; null for a 地區 with no 場面. */
@Composable
fun themeScenes(shell: ShellContext, categoryId: String, from: AppRoute): (@Composable () -> Unit)? =
    if (!shell.hasScenes()) {
        null
    } else {
        {
            val words = shell.learning.catalog.words
            val topicOf = remember(words) { words.mapNotNull { w -> w.category?.let { w.id to it } }.toMap() }
            TopicSceneEntries(shell.app.scenes, shell.direction.destination, categoryId, topicOf, shell.uiLanguage) {
                shell.openScene(it, push = shell.from(from)::push)
            }
        }
    }

/** A word page's 場面 section, leaving out the one it was opened from. */
@Composable
fun WordScenes(shell: ShellContext, wordId: String, fromScene: String?, from: AppRoute, modifier: Modifier) {
    if (!shell.hasScenes()) return
    Box(modifier) {
        WordSceneSection(shell.app.scenes, shell.direction.destination, wordId, fromScene?.let(::SceneId), shell.uiLanguage, shell.sceneMember, shell.ownerId) {
            shell.openScene(it, push = shell.from(from)::push)
        }
    }
}

/** From the third scene on, practice is for 永久會員. */
internal val ShellContext.sceneMember: Boolean get() = tier != MembershipTier.Free

/**
 * A locked 場面 is the paid content itself — its lines, replies and audio —
 * so a free account taps through to 會員方案, not to the scene's page. Only
 * once the plan is known: before then a member's restored page stays blank
 * rather than bouncing them to the paywall.
 */
private fun ShellContext.sceneLocked(id: SceneId, catalog: SceneCatalog = app.scenes.catalog.value): Boolean =
    entitlement != null && !sceneMember && !sceneIsFree(id, catalog)

private fun ShellContext.sceneIsFree(id: SceneId, catalog: SceneCatalog = app.scenes.catalog.value): Boolean =
    catalog.scene(id)?.canPractise(isMember = false) != false

private fun ShellContext.openScene(id: SceneId, scenes: Scenes = app.scenes, push: (AppRoute) -> Unit) =
    if (sceneLocked(id, scenes.catalog.value)) openMembership() else push(SceneRoute.Detail(id.raw))

/** A locked page reached anyway — a downgrade, a restored stack: 會員方案 takes its place. */
@Composable
private fun ToMembership(route: SceneRoute, shell: ShellContext) {
    LaunchedEffect(route) { shell.from(route).replace(AccountRoute.Membership) }
}

/** A 場面's word ids, as the catalogue's words this account may open. */
private fun ShellContext.sceneWords(scene: SceneId, ids: List<String>): List<SceneWord> {
    val destination = app.scenes.catalog.value.scene(scene)?.destination ?: return emptyList()
    return SceneWords.resolve(ids, learning.catalog.words, studyable, scene = destination, learner = direction.destination)
}
