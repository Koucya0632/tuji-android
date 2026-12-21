package app.tuji.android.scenewalk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tuji.android.R
import app.tuji.android.ShellContext
import app.tuji.android.assistant.AssistantOfferCache
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.MembershipTier
import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.TopicChatOffer
import app.tuji.android.core.model.WalkPartner
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneAccess
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.study.NextStepRow
import app.tuji.android.study.StorySuggestion

/**
 * 場面走一遍's entry: the row on a 場面's 完成頁 and 場面頁 that asks 「要不要跟
 * Moira 走一遍？」 (docs/SCENE_WALKTHROUGH_DESIGN.md §5 in the parent repo).
 * iOS's `SceneWalkOffer`.
 *
 * Like 故事推薦 it is there only when a walk can be started now: the offer was
 * read this launch and its balance covers the dearest reply. Nobody is sent to
 * 付費頁 from here; an account without points sees nothing. The 場面頁 asks for
 * one finished practice first, so the row is not the first thing a new scene
 * shows.
 */
object SceneWalkOffer {

    /**
     * Who Moira plays: the first speaker of a 問句's lines that is not a screen
     * or the register. The server's `partnerOf` reads the same way. This
     * bundle's speakers are the clerk and counter staff, so the other partners
     * the server knows (customer, manager) cannot come from here.
     */
    private fun hasUnsupportedSpeaker(scene: PracticeScene): Boolean = scene.questions.any { question ->
        question.phrasings.any { it.speaker == Phrasing.Speaker.Lifeguard || it.speaker == Phrasing.Speaker.Customer || it.speaker == Phrasing.Speaker.Manager || it.speaker == Phrasing.Speaker.Supervisor || it.speaker == Phrasing.Speaker.Guest || it.speaker == Phrasing.Speaker.Tutor || it.speaker == Phrasing.Speaker.HeadTenant || it.speaker == Phrasing.Speaker.Coworker || it.speaker == Phrasing.Speaker.StationStaff || it.speaker == Phrasing.Speaker.Driver || it.speaker == Phrasing.Speaker.Announcement || it.speaker == Phrasing.Speaker.Teacher || it.speaker == Phrasing.Speaker.SeniorColleague }
    }

    fun partner(scene: PracticeScene): WalkPartner? {
        if (hasUnsupportedSpeaker(scene)) return null
        for (question in scene.questions) {
            for (phrasing in question.phrasings) {
                // The server sync includes only phrasings with text.
                if (phrasing.spoken == null) continue
                when (phrasing.speaker) {
                    Phrasing.Speaker.Screen, Phrasing.Speaker.Register, Phrasing.Speaker.Lifeguard, Phrasing.Speaker.Customer, Phrasing.Speaker.Manager, Phrasing.Speaker.Supervisor, Phrasing.Speaker.Guest, Phrasing.Speaker.Tutor, Phrasing.Speaker.HeadTenant, Phrasing.Speaker.Coworker, Phrasing.Speaker.StationStaff, Phrasing.Speaker.Driver, Phrasing.Speaker.Announcement, Phrasing.Speaker.Teacher, Phrasing.Speaker.SeniorColleague -> continue
                    Phrasing.Speaker.Staff -> return WalkPartner.Staff
                    Phrasing.Speaker.Clerk -> return WalkPartner.Clerk
                }
            }
        }
        return WalkPartner.Clerk
    }

    /**
     * Whether the row is there. The offer must have been read this launch (one
     * kept from an earlier launch may be another account's balance), cover the
     * dearest reply, and the account must be able to walk the 場面. The 場面頁
     * also wants one finished practice.
     */
    fun canOffer(
        entry: AssistantOfferCache.Entry<TopicChatOffer>?,
        scene: PracticeScene,
        hasLifetime: Boolean,
        page: SceneWalkEntry,
        finished: Set<SceneId>,
    ): Boolean {
        if (entry == null || !entry.current || !coversAReply(entry.offer)) return false
        if (hasUnsupportedSpeaker(scene)) return false
        // Japanese 場面 only for now, and only one that is all on the phone.
        if (scene.destination != Destination.JAPAN || !scene.media.isReady) return false
        if (scene.access == SceneAccess.Lifetime && !hasLifetime) return false
        if (page == SceneWalkEntry.Detail && scene.id !in finished) return false
        return true
    }

    /**
     * Whether the balance covers the dearest reply. The server starts a walk
     * whatever the balance, and its first answer would only say 點數不夠了 again.
     */
    fun coversAReply(offer: TopicChatOffer): Boolean = offer.available >= offer.maxPoints

    /**
     * Whether the account counts as 永久會員 for a walk. Only [MembershipTier.Lifetime]:
     * the server checks a lifetime purchase, which a legacy Pro does not have,
     * though Pro can practise the 場面 itself.
     */
    fun hasLifetime(tier: MembershipTier): Boolean = tier == MembershipTier.Lifetime

    /**
     * The row's second line, 「她演店員，換個問法問你 · 每回 1–5 點」. The price
     * and the dot before it never break apart (see [StorySuggestion.detail]).
     * The two parts default to 繁中, which is what the tests read; the row
     * passes them in the interface language.
     */
    fun detail(
        partner: String,
        minPoints: Int,
        maxPoints: Int,
        line: (String) -> String = { "她演${it}，換個問法問你" },
        price: (Int, Int) -> String = { min, max -> "每回 $min–$max 點" },
    ): String = StorySuggestion.detail(words = line(partner), price = price(minPoints, maxPoints))
}

/** 「她演店員」's 店員 in the interface language. */
@Composable
internal fun partnerName(partner: WalkPartner): String = stringResource(
    when (partner) {
        WalkPartner.Clerk -> R.string.scene_speaker_clerk
        WalkPartner.Staff -> R.string.scene_speaker_staff
        WalkPartner.Customer -> R.string.scene_speaker_customer
        WalkPartner.Manager -> R.string.scene_speaker_manager
    },
)

/**
 * The row. Its tap is the page's own: the 完成頁 swaps itself for the walk,
 * the 場面頁 pushes it, so [onOpen] is where that happens. The events: one
 * `shown` per appearance of the row, and a `tapped` with the tap.
 */
@Composable
fun SceneWalkRow(
    scene: PracticeScene,
    offer: TopicChatOffer,
    page: SceneWalkEntry,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    onEvent: (type: String) -> Unit = {},
) {
    val done = page == SceneWalkEntry.Done
    val partner = partnerName(SceneWalkOffer.partner(scene) ?: return)
    val line = stringResource(R.string.scene_walk_line, partner)
    val price = stringResource(R.string.scene_walk_price, offer.minPoints, offer.maxPoints)
    LaunchedEffect(scene.id, page) { onEvent(if (done) "scene_walk_done_shown" else "scene_walk_detail_shown") }
    NextStepRow(
        title = stringResource(R.string.scene_walk_title),
        detail = SceneWalkOffer.detail(partner, offer.minPoints, offer.maxPoints, { line }, { _, _ -> price }),
        onClick = {
            onEvent(if (done) "scene_walk_done_tapped" else "scene_walk_detail_tapped")
            onOpen()
        },
        modifier = modifier.testTag("scene.walkRow"),
    )
}

/**
 * Where a page puts the row: reads the offer, then shows the row or nothing.
 * [onOpen] is the page's own way into the walk.
 */
@Composable
fun SceneWalkSlot(shell: ShellContext, scene: PracticeScene, page: SceneWalkEntry, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val app = shell.app
    val owner = shell.ownerId ?: return
    val cache = app.assistantCaches.sceneWalkOffer
    val revision by cache.revision.collectAsStateWithLifecycle()
    val language = shell.uiLang
    val entry by produceState<AssistantOfferCache.Entry<TopicChatOffer>?>(null, owner, revision, language) {
        cache.prefetch(owner) { app.sceneWalk.list(language).offer }
        value = cache.entry(owner)
    }
    val book by app.scenes.progress.book.collectAsState()
    val shown = entry
    if (shown != null && SceneWalkOffer.canOffer(shown, scene, SceneWalkOffer.hasLifetime(shell.tier), page, book.finishedScenes)) {
        SceneWalkRow(scene, shown.offer, page, onOpen, modifier, onEvent = { app.analytics.sceneWalk(it, scene.id.raw) })
    }
}
