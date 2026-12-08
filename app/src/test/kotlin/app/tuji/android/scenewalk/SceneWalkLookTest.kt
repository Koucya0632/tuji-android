package app.tuji.android.scenewalk

import app.tuji.android.R
import app.tuji.android.core.design.MascotPose
import app.tuji.android.core.model.ChatTargetText
import app.tuji.android.core.model.SceneWalkMessage
import app.tuji.android.core.model.SceneWalkState
import app.tuji.android.core.model.SceneWalkSummary
import app.tuji.android.core.model.SceneWalkTurn
import app.tuji.android.core.model.SceneWalkUserLine
import app.tuji.android.core.model.TopicChatPending
import app.tuji.android.scenewalk.SceneWalkModel.Failure
import app.tuji.android.scenewalk.SceneWalkModel.Outgoing
import app.tuji.android.scenewalk.SceneWalkModel.Phase
import app.tuji.android.scenewalk.SceneWalkModel.Ui
import app.tuji.android.scenewalk.SceneWalkModel.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the 走一遍 screen shows for a state: the rules the screen draws by,
 * apart from the drawing. Assertions are on decisions, and on which sentence
 * (never its words).
 */
class SceneWalkLookTest {

    private fun ai(id: String, closing: Boolean = false) =
        SceneWalkMessage(id = id, kind = "ai", ai = SceneWalkTurn(line = ChatTargetText("いらっしゃいませ"), closing = closing))

    private fun user(id: String) = SceneWalkMessage(id = id, kind = "user", user = SceneWalkUserLine("はい"))

    private fun walk(
        messages: List<SceneWalkMessage> = listOf(ai("a1"), user("u1"), ai("a2")),
        status: String = "active",
        pending: TopicChatPending? = null,
        needsOpening: Boolean = false,
    ) = SceneWalkState(
        walk = SceneWalkSummary(id = "w", sceneId = "cafe", sceneTitle = "咖啡廳", routeId = "main", routeTitle = "內用", status = status),
        messages = messages,
        pending = pending,
        needsOpening = needsOpening,
    )

    private fun ready(state: SceneWalkState = walk(), outgoing: Outgoing? = null, subtitles: Boolean = false, work: Work? = null, failure: Failure? = null) =
        Ui(phase = Phase.Ready, state = state, outgoing = outgoing, subtitlesShown = subtitles, work = work, actionFailure = failure)

    private fun outgoing(status: Outgoing.Status) = Outgoing("r1", "はい", emptyList(), "a2", status)

    @Test fun `Moira waves while waiting, thinks while she writes, and says goodbye at the end`() {
        assertEquals(MascotPose.Wave, SceneWalkLook.pose(ready()))
        assertEquals(MascotPose.Think, SceneWalkLook.pose(ready(outgoing = outgoing(Outgoing.Status.Sending))))
        assertEquals(MascotPose.Think, SceneWalkLook.pose(Ui(phase = Phase.Loading)))
        assertEquals(MascotPose.Think, SceneWalkLook.pose(ready(state = walk(messages = emptyList(), needsOpening = true), work = Work.Opening)))
        assertEquals(MascotPose.Cheer, SceneWalkLook.pose(ready(state = walk(status = "ended"))))
        assertEquals(MascotPose.Cheer, SceneWalkLook.pose(ready(state = walk(messages = listOf(ai("a1", closing = true))))))
    }

    @Test fun `the opening is said to be coming only while it is written, not while a walk is read`() {
        assertFalse("loading may be a walk that already has its opening", SceneWalkLook.openingInProgress(Ui(phase = Phase.Loading)))
        val missing = walk(messages = emptyList(), needsOpening = true)
        assertFalse("an opening that did not come is not coming", SceneWalkLook.openingInProgress(ready(state = missing)))
        assertTrue(SceneWalkLook.openingInProgress(ready(state = missing, work = Work.Opening)))
        assertTrue(SceneWalkLook.openingInProgress(ready(state = missing, work = Work.Starting)))
        assertTrue(SceneWalkLook.openingInProgress(ready(state = walk(messages = emptyList(), pending = TopicChatPending("o1", "opening")))))
    }

    @Test fun `out of points, nothing more can be answered, though the walk can still end`() {
        val refused = ready(outgoing = outgoing(Outgoing.Status.Failed(Failure.InsufficientPoints)))
        assertTrue(refused.canAnswer)
        assertTrue(SceneWalkLook.outOfPoints(refused))
        assertFalse(SceneWalkLook.answerable(refused))

        val openingRefused = ready(state = walk(messages = emptyList(), needsOpening = true), failure = Failure.InsufficientPoints)
        assertTrue(SceneWalkLook.outOfPoints(openingRefused))

        assertTrue("another failure leaves the replies there", SceneWalkLook.answerable(ready(outgoing = outgoing(Outgoing.Status.Failed(Failure.Offline)))))
        assertFalse("nor while an answer is on its way", SceneWalkLook.answerable(ready(outgoing = outgoing(Outgoing.Status.Sending))))
    }

    @Test fun `履歷 leaves out the line being answered while 字幕 is closed`() {
        assertEquals(listOf("a1", "u1"), SceneWalkLook.log(ready()).map { it.id })
        assertEquals(listOf("a1", "u1", "a2"), SceneWalkLook.log(ready(subtitles = true)).map { it.id })
        val ended = ready(state = walk(messages = listOf(ai("a1"), user("u1"), ai("a2", closing = true))))
        assertEquals("an ended walk has nothing left to answer", 3, SceneWalkLook.log(ended).size)
    }

    @Test fun `an answer that did not get there never says whether it was charged`() {
        assertEquals(R.string.scene_walk_undelivered, SceneWalkLook.answerSentence(Failure.Undelivered))
        assertEquals(R.string.scene_walk_answer_offline, SceneWalkLook.answerSentence(Failure.Offline))
        assertEquals(R.string.scene_walk_out_of_points, SceneWalkLook.answerSentence(Failure.InsufficientPoints))
    }

    @Test fun `every failed answer has its sentence`() {
        val sentences = mapOf(
            Failure.Offline to R.string.scene_walk_answer_offline,
            Failure.Undelivered to R.string.scene_walk_undelivered,
            Failure.InsufficientPoints to R.string.scene_walk_out_of_points,
            Failure.SceneUnavailable to R.string.scene_walk_failure_scene,
            // Among them a reply that landed, was charged, and then came back
            // broken (an unreadable body, a 5xx after the commit).
            Failure.Failed to R.string.scene_walk_answer_failed,
            Failure.RateLimited to R.string.scene_walk_answer_failed,
            Failure.Busy to R.string.scene_walk_answer_failed,
            Failure.SignedOut to R.string.scene_walk_answer_failed,
            Failure.Unavailable to R.string.scene_walk_answer_failed,
            Failure.Outdated to R.string.scene_walk_answer_failed,
            Failure.AssistLimit to R.string.scene_walk_answer_failed,
            Failure.Ended to R.string.scene_walk_answer_failed,
        )
        assertEquals(Failure.entries.toSet(), sentences.keys)
        Failure.entries.forEach { assertEquals(it.name, sentences.getValue(it), SceneWalkLook.answerSentence(it)) }
    }

    /**
     * The one test here on words, because the words are the finding: a failed
     * answer may have been charged, so its sentence may promise only what a
     * resend under the same request id keeps — no second charge — never that
     * nothing was charged.
     */
    @Test fun `a failed answer never says nothing was charged`() {
        val claims = listOf("沒有扣點", "没有扣点", "Nothing was charged", "No points were charged", "使われていません")
        for (folder in listOf("values", "values-zh-rTW", "values-zh-rCN", "values-ja")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            val sentence = Regex("<string name=\"scene_walk_answer_failed\">(.*?)</string>").find(xml)?.groupValues?.get(1)
            assertNotNull(folder, sentence)
            claims.forEach { assertFalse("$folder: $sentence", it in sentence!!) }
        }
    }

    @Test fun `a spent 幫我表達 says so, not that the walk is out of reach`() {
        assertEquals(R.string.scene_walk_assist_limit, SceneWalkLook.failureSentence(Failure.AssistLimit))
    }

    @Test fun `a walk out of points or out of reach is not offered again`() {
        assertFalse(SceneWalkLook.retryable(Failure.InsufficientPoints))
        assertFalse(SceneWalkLook.retryable(Failure.SceneUnavailable))
        assertTrue(SceneWalkLook.retryable(Failure.Offline))
        assertTrue(SceneWalkLook.retryable(Failure.Unavailable))
    }
}
