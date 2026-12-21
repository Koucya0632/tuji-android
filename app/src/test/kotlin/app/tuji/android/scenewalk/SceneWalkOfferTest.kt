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
import org.junit.Assert.assertTrue
import org.junit.Test

/** 走一遍's entry row: when it shows, who Moira plays, and the line under it. Decisions, not sentences. */
class SceneWalkOfferTest {

    private fun entry(available: Int, current: Boolean = true) =
        AssistantOfferCache.Entry(TopicChatOffer(minPoints = 1, maxPoints = 5, available = available), current)

    private fun scene(id: String, access: SceneAccess = SceneAccess.Free, speakers: List<Phrasing.Speaker>): PracticeScene {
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

    @Test fun `protected words do not disable an otherwise supported walk partner`() {
        val protected = konbini.copy(schemaVersion = 4, questions = konbini.questions.map {
            it.copy(wordIds = listOf("secret"), wordReveal = SceneQuestion.WordReveal.AfterResolution)
        })
        assertEquals(SceneWalkOffer.partner(konbini), SceneWalkOffer.partner(protected))
        assertEquals(WalkPartner.Clerk, SceneWalkOffer.partner(protected))
        // Shelf remains closed to schema 4; this comparison does not open it.
    }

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

    @Test fun `lifeguard cannot be offered as a walk partner`() {
        val question = konbini.questions.single()
        val lifeguard = question.copy(phrasings = question.phrasings.map { it.copy(speaker = Phrasing.Speaker.Lifeguard) })
        val future = konbini.copy(schemaVersion = 4, questions = listOf(lifeguard))
        assertFalse(can(entry(available = 50), future))
        assertEquals(null, SceneWalkOffer.partner(future))
    }

    @Test fun `customer cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val customer = question.copy(phrasings = question.phrasings.map { it.copy(speaker = Phrasing.Speaker.Customer) })
        val future = konbini.copy(schemaVersion = 4, questions = listOf(customer))
        assertFalse(can(entry(available = 50), future))
        assertEquals(null, SceneWalkOffer.partner(future))
        val mixed = konbini.copy(schemaVersion = 4, questions = listOf(question, customer))
        assertFalse(can(entry(available = 50), mixed))
        assertEquals(null, SceneWalkOffer.partner(mixed))
    }

    @Test fun `manager in any phrasing cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val manager = question.copy(phrasings = question.phrasings.map { it.copy(speaker = Phrasing.Speaker.Manager) })
        for (questions in listOf(listOf(manager), listOf(question, manager), listOf(manager, question))) {
            val future = konbini.copy(schemaVersion = 4, questions = questions)
            assertFalse(can(entry(available = 50), future))
            assertEquals(null, SceneWalkOffer.partner(future))
        }
    }

    @Test fun `supervisor in any phrasing cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val supervisor = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
            p.copy(id = PhrasingId("konbini.other.p$i"), speaker = Phrasing.Speaker.Supervisor)
        })
        for (questions in listOf(listOf(supervisor), listOf(question, supervisor), listOf(supervisor, question))) {
            val future = konbini.copy(schemaVersion = 4, questions = questions)
            assertFalse(can(entry(available = 50), future))
            assertEquals(null, SceneWalkOffer.partner(future))
        }
    }

    @Test fun `guest in any phrasing cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val guest = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
            p.copy(id = PhrasingId("konbini.other.p$i"), speaker = Phrasing.Speaker.Guest)
        })
        for (questions in listOf(listOf(guest), listOf(question, guest), listOf(guest, question))) {
            val future = konbini.copy(schemaVersion = 4, questions = questions)
            assertFalse(can(entry(available = 50), future))
            assertEquals(null, SceneWalkOffer.partner(future))
        }
    }

    @Test fun `tutor in any phrasing cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val tutor = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
            p.copy(id = PhrasingId("konbini.other.p$i"), speaker = Phrasing.Speaker.Tutor)
        })
        for (questions in listOf(listOf(tutor), listOf(question, tutor), listOf(tutor, question))) {
            val future = konbini.copy(schemaVersion = 4, questions = questions)
            assertFalse(can(entry(available = 50), future))
            assertEquals(null, SceneWalkOffer.partner(future))
        }
    }

    @Test fun `headTenant in any phrasing cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val headTenant = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
            p.copy(id = PhrasingId("konbini.other.p$i"), speaker = Phrasing.Speaker.HeadTenant)
        })
        for (questions in listOf(listOf(headTenant), listOf(question, headTenant), listOf(headTenant, question))) {
            val future = konbini.copy(schemaVersion = 4, questions = questions)
            assertFalse(can(entry(available = 50), future))
            assertEquals(null, SceneWalkOffer.partner(future))
        }
    }

    @Test fun `coworker in any phrasing cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val coworker = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
            p.copy(id = PhrasingId("konbini.other.p$i"), speaker = Phrasing.Speaker.Coworker)
        })
        for (questions in listOf(listOf(coworker), listOf(question, coworker), listOf(coworker, question))) {
            val future = konbini.copy(schemaVersion = 4, questions = questions)
            assertFalse(can(entry(available = 50), future))
            assertEquals(null, SceneWalkOffer.partner(future))
        }
    }

    @Test fun `stationStaff in any phrasing cannot be offered or mapped as a walk partner`() {
        val question = konbini.questions.single()
        val stationStaff = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
            p.copy(id = PhrasingId("konbini.other.p$i"), speaker = Phrasing.Speaker.StationStaff)
        })
        for (questions in listOf(listOf(stationStaff), listOf(question, stationStaff), listOf(stationStaff, question))) {
            val future = konbini.copy(schemaVersion = 4, questions = questions)
            assertFalse(can(entry(available = 50), future))
            assertEquals(null, SceneWalkOffer.partner(future))
        }
    }

    @Test fun `driver and announcement never offer or map even when mixed`() {
        val question = konbini.questions.single()
        for (speaker in listOf(Phrasing.Speaker.Driver, Phrasing.Speaker.Announcement)) {
            val other = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
                p.copy(id = PhrasingId("konbini.other.p$i"), speaker = speaker)
            })
            for (questions in listOf(listOf(other), listOf(question, other), listOf(other, question))) {
                val future = konbini.copy(schemaVersion = 4, questions = questions)
                assertFalse(can(entry(available = 50), future))
                assertEquals(null, SceneWalkOffer.partner(future))
            }
        }
    }

    @Test fun `teacher and seniorColleague never offer or map even when mixed`() {
        val question = konbini.questions.single()
        for (speaker in listOf(Phrasing.Speaker.Teacher, Phrasing.Speaker.SeniorColleague)) {
            val other = question.copy(id = SceneQuestionId("konbini.other"), phrasings = question.phrasings.mapIndexed { i, p ->
                p.copy(id = PhrasingId("konbini.other.p$i"), speaker = speaker)
            })
            for (questions in listOf(listOf(other), listOf(question, other), listOf(other, question))) {
                val future = konbini.copy(schemaVersion = 4, questions = questions)
                assertFalse(can(entry(available = 50), future))
                assertEquals(null, SceneWalkOffer.partner(future))
            }
        }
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

    @Test fun `silent phrasing is excluded from partner just like server sync`() {
        val question = konbini.questions.single()
        val first = question.phrasings.first().copy(speaker = Phrasing.Speaker.Staff, spoken = null)
        val spoken = question.phrasings.last().copy(speaker = Phrasing.Speaker.Clerk)
        val sample = konbini.copy(questions = listOf(question.copy(phrasings = listOf(first, spoken))))
        assertEquals(WalkPartner.Clerk, SceneWalkOffer.partner(sample))
    }

    @Test fun `detail keeps the price on one line`() {
        assertEquals(
            "她演店員，換個問法問你" + " · " + StorySuggestion.unbreakable("每回 1–5 點"),
            SceneWalkOffer.detail(partner = "店員", minPoints = 1, maxPoints = 5),
        )
    }
}
