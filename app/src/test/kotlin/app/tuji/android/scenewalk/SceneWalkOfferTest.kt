package app.tuji.android.scenewalk

import app.tuji.android.assistant.AssistantOfferCache
import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.MembershipTier
import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.TopicChatOffer
import app.tuji.android.core.model.WalkPartner
import app.tuji.android.core.scenes.LocalizedText
import app.tuji.android.core.scenes.Phrasing
import app.tuji.android.core.scenes.PhrasingId
import app.tuji.android.core.scenes.PracticeScene
import app.tuji.android.core.scenes.SceneAccess
import app.tuji.android.core.scenes.SceneAudience
import app.tuji.android.core.scenes.SceneAudiences
import app.tuji.android.core.scenes.SceneChoice
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneMedia
import app.tuji.android.core.scenes.SceneMediaFile
import app.tuji.android.core.scenes.SceneQuestion
import app.tuji.android.core.scenes.SceneQuestionId
import app.tuji.android.core.scenes.SceneResponse
import app.tuji.android.core.scenes.SpokenLine
import app.tuji.android.study.StorySuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 走一遍's entry row: when it shows, who Moira plays, and the line under it. Decisions, not sentences. */
class SceneWalkOfferTest {

    private fun entry(available: Int, current: Boolean = true) =
        AssistantOfferCache.Entry(TopicChatOffer(minPoints = 1, maxPoints = 5, available = available), current)

    private fun scene(
        id: String,
        access: SceneAccess = SceneAccess.Free,
        speakers: List<Phrasing.Speaker>,
        named: LocalizedText? = null,
    ): PracticeScene {
        val text = LocalizedText("t", "t", "t")
        val phrasings = speakers.mapIndexed { n, speaker ->
            Phrasing(
                id = PhrasingId("$id.p$n"),
                role = if (n == 0) Phrasing.Role.First else Phrasing.Role.Review,
                speaker = speaker,
                speed = Phrasing.Speed.Normal,
                ambience = false,
                spoken = SpokenLine("いらっしゃいませ", "Aoede", "$id.p$n.mp3"),
                screen = null,
                speakerName = named,
            )
        }
        val question = SceneQuestion(
            id = SceneQuestionId("$id.q"),
            kind = SceneQuestion.Kind.Listening,
            goal = text,
            phrasings = phrasings,
            choices = listOf(SceneChoice("a", text, true), SceneChoice("b", text, false), SceneChoice("c", text, false)),
            response = SceneResponse("はい", null),
            explanation = text,
            wordIds = emptyList(),
        )
        return PracticeScene(
            schemaVersion = 3,
            id = SceneId(id),
            revision = 1,
            destination = Destination.JAPAN,
            audience = SceneAudiences(SceneAudience.Travel),
            access = access,
            title = text,
            summary = text,
            questions = listOf(question),
        )
    }

    private val konbini = scene("konbini", speakers = listOf(Phrasing.Speaker.Clerk, Phrasing.Speaker.Clerk))

    private fun can(
        entry: AssistantOfferCache.Entry<TopicChatOffer>?,
        scene: PracticeScene = konbini,
        lifetime: Boolean = false,
        page: SceneWalkEntry = SceneWalkEntry.Done,
        finished: Set<SceneId> = emptySet(),
    ) = SceneWalkOffer.canOffer(entry, scene, lifetime, page, finished)

    @Test fun `hidden without a current offer`() {
        assertFalse(can(null, lifetime = true))
        assertFalse(can(entry(available = 500, current = false), lifetime = true))
    }

    @Test fun `hidden below one replys ceiling`() {
        assertFalse(can(entry(available = 4), lifetime = true))
    }

    @Test fun `shown on the done page with five points`() {
        assertTrue(can(entry(available = 5)))
    }

    @Test fun `detail page needs the scene finished once`() {
        val e = entry(available = 50)
        assertFalse(can(e, page = SceneWalkEntry.Detail))
        assertTrue(can(e, page = SceneWalkEntry.Detail, finished = setOf(konbini.id)))
    }

    @Test fun `lifetime scene needs lifetime`() {
        val locked = scene("onsen", access = SceneAccess.Lifetime, speakers = listOf(Phrasing.Speaker.Clerk))
        val e = entry(available = 50)
        assertFalse(can(e, locked, lifetime = false))
        assertTrue(can(e, locked, lifetime = true))
    }

    @Test fun `only a Japanese scene that is all here is walked`() {
        val e = entry(available = 50)
        assertTrue(can(e, konbini))
        assertFalse(can(e, konbini.copy(destination = Destination.AUSTRALIA)))
        val missing = SceneMedia(missing = listOf(SceneMediaFile("k.mp3", "a".repeat(64) + ".mp3", 1)))
        assertFalse(can(e, konbini.copy(media = missing)))
    }

    @Test fun `only a lifetime purchase counts as lifetime`() {
        assertTrue(SceneWalkOffer.hasLifetime(MembershipTier.Lifetime))
        // A legacy Pro can practise the scene, but the server refuses its walk.
        assertFalse(SceneWalkOffer.hasLifetime(MembershipTier.Pro))
        assertFalse(SceneWalkOffer.hasLifetime(MembershipTier.Free))
    }

    @Test fun `partner is the clerk at the konbini and staff at the post office`() {
        assertEquals(WalkPartner.Clerk, SceneWalkOffer.partner(konbini))
        val post = scene(
            "post",
            speakers = listOf(Phrasing.Speaker.Screen, Phrasing.Speaker.Register, Phrasing.Speaker.Staff, Phrasing.Speaker.Clerk),
        )
        assertEquals(WalkPartner.Staff, SceneWalkOffer.partner(post))
    }

    @Test fun `Moira plays whom the scene says serves there`() {
        val driver = LocalizedText("司機", "司机", "Driver")
        val taxi = scene("taxi", speakers = listOf(Phrasing.Speaker.Screen, Phrasing.Speaker.Clerk), named = driver)
        assertEquals(driver, SceneWalkOffer.nameIn(taxi, WalkPartner.Clerk))
        // Somebody else, whom only the server knows about, is not the driver.
        assertNull(SceneWalkOffer.nameIn(taxi, WalkPartner.Customer))
        assertNull(SceneWalkOffer.nameIn(konbini, WalkPartner.Clerk))
        assertNull(SceneWalkOffer.nameIn(null, WalkPartner.Clerk))
    }

    @Test fun `detail keeps the price on one line`() {
        assertEquals(
            "她演店員，換個問法問你" + " · " + StorySuggestion.unbreakable("每回 1–5 點"),
            SceneWalkOffer.detail(partner = "店員", minPoints = 1, maxPoints = 5),
        )
    }
}
