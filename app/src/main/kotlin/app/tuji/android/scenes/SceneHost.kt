package app.tuji.android.scenes

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
import app.tuji.android.scenewalk.SceneWalkSlot
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiNavBar

/** 場面練習's three pages. */
@Composable
fun SceneHost(route: SceneRoute, shell: ShellContext) {
    val page = shell.from(route)
    val scenes = shell.app.scenes
    when (route) {
        SceneRoute.All -> SceneListScreen(
            scenes = scenes,
            destination = shell.direction.destination,
            language = shell.uiLanguage,
            isMember = shell.sceneMember,
            onBack = page::pop,
            onOpen = { shell.openScene(it) { route -> page.push(route) } },
        )

        is SceneRoute.Detail -> if (shell.sceneLocked(SceneId(route.sceneId))) {
            ToMembership(route, shell)
        } else if (shell.sceneMember || shell.sceneIsFree(SceneId(route.sceneId))) SceneDetailScreen(
            scenes = scenes,
            sceneId = SceneId(route.sceneId),
            language = shell.uiLanguage,
            isMember = shell.sceneMember,
            onBack = page::pop,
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

        is SceneRoute.Practice -> if (shell.sceneLocked(SceneId(route.sceneId))) {
            ToMembership(route, shell)
        } else if (shell.sceneMember || shell.sceneIsFree(SceneId(route.sceneId))) ScenePracticeScreen(
            scenes = scenes,
            sceneId = SceneId(route.sceneId),
            routeId = route.routeId,
            language = shell.uiLanguage,
            isMember = shell.sceneMember,
            onClose = page::pop,
            onDone = { page.move { select(AppRoute.Today) } },
            onUnlock = shell::openMembership,
            relatedWords = { ids -> shell.sceneWords(SceneId(route.sceneId), ids) },
            onOpenWord = { page.openWord(it, fromScene = route.sceneId) },
            walkRow = { scene, modifier ->
                SceneWalkSlot(shell, scene, SceneWalkEntry.Done, modifier = modifier, onOpen = {
                    // The walk takes the practice's place, so back goes to the 場面頁.
                    scenes.endSession()
                    page.replace(SceneRoute.Walk(SceneWalkOpen.Scene(route.sceneId, SceneWalkEntry.Done)))
                })
            },
        )

        // Task 6 draws the walk itself; until then this stands in for it.
        is SceneRoute.Walk -> SceneWalkPlaceholder(onBack = page::pop)
    }
}

/** This device's 場面 progress is per account: switched as the account is. */
@Composable
fun SceneProgressAccount(shell: ShellContext) {
    val owner = shell.ownerId
    LaunchedEffect(owner) {
        if (owner != null) shell.app.scenes.progress.use(owner) else shell.app.scenes.progress.reset()
    }
}

/** Whether the learner's 地區 has any 場面 in this build. */
private val ShellContext.hasScenes: Boolean get() = !app.scenes.catalog.scenesIn(direction.destination).isEmpty

/** 今天's scene card; null for a 地區 with no 場面. */
fun sceneTodayCard(shell: ShellContext): (@Composable (Modifier) -> Unit)? =
    if (!shell.hasScenes) {
        null
    } else {
        { modifier ->
            SceneTodayCard(
                scenes = shell.app.scenes,
                destination = shell.direction.destination,
                language = shell.uiLanguage,
                isMember = shell.sceneMember,
                onOpenList = { shell.push(SceneRoute.All) },
                onOpen = { shell.openScene(it, shell::push) },
                modifier = modifier,
            )
        }
    }

/** A theme page's 場面 row; null for a 地區 with no 場面. */
fun themeScenes(shell: ShellContext, categoryId: String, from: AppRoute): (@Composable () -> Unit)? =
    if (!shell.hasScenes) {
        null
    } else {
        {
            val words = shell.learning.catalog.words
            val topicOf = remember(words) { words.mapNotNull { w -> w.category?.let { w.id to it } }.toMap() }
            TopicSceneEntries(shell.app.scenes, shell.direction.destination, categoryId, topicOf, shell.uiLanguage) {
                shell.openScene(it, shell.from(from)::push)
            }
        }
    }

/** A word page's 場面 section, leaving out the one it was opened from. */
@Composable
fun WordScenes(shell: ShellContext, wordId: String, fromScene: String?, from: AppRoute, modifier: Modifier) {
    if (!shell.hasScenes) return
    Box(modifier) {
        WordSceneSection(shell.app.scenes, shell.direction.destination, wordId, fromScene?.let(::SceneId), shell.uiLanguage, shell.sceneMember) {
            shell.openScene(it, shell.from(from)::push)
        }
    }
}

/** From the third scene on, practice is for 永久會員. */
private val ShellContext.sceneMember: Boolean get() = tier != MembershipTier.Free

/**
 * A locked 場面 is the paid content itself — its lines, replies and audio —
 * so a free account taps through to 會員方案, not to the scene's page. Only
 * once the plan is known: before then a member's restored page stays blank
 * rather than bouncing them to the paywall.
 */
private fun ShellContext.sceneLocked(id: SceneId): Boolean =
    entitlement != null && !sceneMember && !sceneIsFree(id)

private fun ShellContext.sceneIsFree(id: SceneId): Boolean =
    app.scenes.catalog.scene(id)?.canPractise(isMember = false) != false

private fun ShellContext.openScene(id: SceneId, push: (AppRoute) -> Unit) =
    if (sceneLocked(id)) openMembership() else push(SceneRoute.Detail(id.raw))

/** A locked page reached anyway — a downgrade, a restored stack: 會員方案 takes its place. */
@Composable
private fun ToMembership(route: SceneRoute, shell: ShellContext) {
    LaunchedEffect(route) { shell.from(route).replace(AccountRoute.Membership) }
}

/** A 場面's word ids, as the catalogue's words this account may open. */
private fun ShellContext.sceneWords(scene: SceneId, ids: List<String>): List<SceneWord> {
    val destination = app.scenes.catalog.scene(scene)?.destination ?: return emptyList()
    return SceneWords.resolve(ids, learning.catalog.words, studyable, scene = destination, learner = direction.destination)
}

/** Stands in until the walk's own screen lands. */
@Composable
private fun SceneWalkPlaceholder(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        TujiNavBar(onLeading = onBack, leadingLabel = androidx.compose.ui.res.stringResource(app.tuji.android.R.string.scene_back))
    }
}
