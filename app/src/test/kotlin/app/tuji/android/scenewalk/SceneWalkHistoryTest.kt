package app.tuji.android.scenewalk

import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.SceneWalkList
import app.tuji.android.core.model.SceneWalkState
import app.tuji.android.core.model.SceneWalkSummary
import app.tuji.android.core.model.TopicChatSummary
import app.tuji.android.core.model.WalkSupport
import app.tuji.android.core.network.SceneWalking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 對話紀錄 lists walks beside topic chats, newest first. A walk list that fails
 * to load never hides the topic chats. iOS's `SceneWalkHistoryTests`, plus the
 * row's real subtitle and the delete the iOS review asked for.
 */
class SceneWalkHistoryTest {

    private class FakeWalks : SceneWalking {
        var walks: List<SceneWalkSummary> = emptyList()
        var fails = false
        val deleted = mutableListOf<String>()
        /** The next list waits for this before answering, with the walks as they were when asked. */
        var listGate: CompletableDeferred<Unit>? = null

        override suspend fun list(uiLanguage: String): SceneWalkList {
            if (fails) error("down")
            val answer = walks
            listGate?.let { listGate = null; it.await() }
            return SceneWalkList(walks = answer)
        }

        override suspend fun delete(id: String) {
            if (fails) error("down")
            deleted += id
        }

        override suspend fun start(requestId: String, uiLanguage: String, sceneId: String, sceneRevision: Int, entry: SceneWalkEntry, fresh: Boolean): SceneWalkState = error("unused")
        override suspend fun read(id: String, uiLanguage: String): SceneWalkState = error("unused")
        override suspend fun opening(id: String, requestId: String, uiLanguage: String): SceneWalkState = error("unused")
        override suspend fun reply(id: String, requestId: String, uiLanguage: String, text: String, replyTo: String, support: List<WalkSupport>): SceneWalkState = error("unused")
        override suspend fun express(id: String, requestId: String, uiLanguage: String, idea: String): SceneWalkState = error("unused")
        override suspend fun stop(id: String, requestId: String): Boolean = error("unused")
        override suspend fun end(id: String, requestId: String, uiLanguage: String): SceneWalkState = error("unused")
    }

    private fun topic(id: String, updatedAt: String) =
        TopicChatSummary(id = id, learningDirection = "zh-ja", topicId = "street", topicName = "街上", status = "ended", updatedAt = updatedAt, answers = 2)

    private fun walk(id: String, updatedAt: String) = SceneWalkSummary(
        id = id, sceneId = "konbini-checkout", sceneTitle = "便利商店結帳", routeId = "bento", routeTitle = "買便當",
        status = "ended", createdAt = updatedAt, updatedAt = updatedAt, answers = 3, spent = 4,
    )

    @Test fun `merged lists newest first across topics and walks, whatever shape the timestamps have`() {
        val items = mergedHistory(
            topics = listOf(topic("t-old", "2026-12-01T00:00:00Z"), topic("t-new", "2026-12-06T00:00:00Z")),
            walks = listOf(walk("w-mid", "2026-12-04T00:00:00.000Z")),
        )
        assertEquals(listOf("t-new", "w-mid", "t-old"), items.map { it.id })
    }

    @Test fun `a plain string compare would get this wrong, an instant compare does not`() {
        // "…00Z" sorts after "…00.500Z" as text, but 00.500 is the later moment.
        val items = mergedHistory(
            topics = listOf(topic("t", "2026-12-04T00:00:00Z")),
            walks = listOf(walk("w", "2026-12-04T00:00:00.500Z")),
        )
        assertEquals(listOf("w", "t"), items.map { it.id })
    }

    @Test fun `a walk row is titled by the scene and subtitled with the route, a topic row with its answers`() {
        val walkRow = ChatHistoryItem.Walk(walk("w1", "2026-12-04T00:00:00.000Z"))
        val topicRow = ChatHistoryItem.Topic(topic("t", "2026-12-01T00:00:00Z"))
        assertEquals("便利商店結帳", walkRow.title)
        assertEquals("街上", topicRow.title)
        val answers = { n: Int -> "回答 $n 次" }
        val route = { r: String -> "走一遍 · $r" }
        assertEquals("走一遍 · 買便當", walkRow.subtitle(answers, route))
        assertEquals("回答 2 次", topicRow.subtitle(answers, route))
    }

    @Test fun `a failing walk list leaves the topic chats showing`() = runTest {
        val fake = FakeWalks().apply { fails = true }
        val walks = ChatHistoryWalks(fake) { "zh-Hant" }
        assertFalse(walks.load())
        assertTrue(walks.walks.value.isEmpty())
        assertEquals(listOf("t1"), mergedHistory(listOf(topic("t1", "2026-12-01T00:00:00Z")), walks.walks.value).map { it.id })
    }

    @Test fun `a failed refresh keeps the walks already listed`() = runTest {
        val fake = FakeWalks().apply { walks = listOf(walk("w1", "2026-12-04T00:00:00Z")) }
        val walks = ChatHistoryWalks(fake) { "zh-Hant" }
        assertTrue(walks.load())
        fake.fails = true
        assertFalse(walks.load())
        assertEquals(listOf("w1"), walks.walks.value.map { it.id })
    }

    @Test fun `deleting a walk calls the server and removes its row`() = runTest {
        val fake = FakeWalks().apply { walks = listOf(walk("w1", "2026-12-04T00:00:00Z"), walk("w2", "2026-12-05T00:00:00Z")) }
        val walks = ChatHistoryWalks(fake) { "zh-Hant" }
        walks.load()
        assertTrue(walks.delete("w1"))
        assertEquals(listOf("w1"), fake.deleted)
        assertEquals(listOf("w2"), mergedHistory(emptyList(), walks.walks.value).map { it.id })
    }

    @Test fun `a load already on its way does not bring a deleted walk back`() = runTest {
        val fake = FakeWalks().apply { walks = listOf(walk("w1", "2026-12-04T00:00:00Z"), walk("w2", "2026-12-05T00:00:00Z")) }
        val walks = ChatHistoryWalks(fake) { "zh-Hant" }
        walks.load()
        // A refresh that read the list before the delete, and answers after it.
        val gate = CompletableDeferred<Unit>().also { fake.listGate = it }
        val loading = launch { walks.load() }
        runCurrent()
        assertTrue(walks.delete("w1"))
        gate.complete(Unit)
        loading.join()
        assertEquals(listOf("w2"), walks.walks.value.map { it.id })
    }

    @Test fun `a walk that could not be deleted stays in the list`() = runTest {
        val fake = FakeWalks().apply { walks = listOf(walk("w1", "2026-12-04T00:00:00Z")) }
        val walks = ChatHistoryWalks(fake) { "zh-Hant" }
        walks.load()
        fake.fails = true
        assertFalse(walks.delete("w1"))
        assertEquals(listOf("w1"), walks.walks.value.map { it.id })
        assertNull(fake.deleted.firstOrNull())
    }
}
