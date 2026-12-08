package app.tuji.android.scenewalk

import app.tuji.android.core.model.SceneWalkSummary
import app.tuji.android.core.model.TopicChatSummary
import app.tuji.android.core.network.SceneWalking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/** 對話紀錄 — one list for topic chats and 走一遍 walks. iOS's `ChatHistoryItem`. */
sealed interface ChatHistoryItem {
    val id: String

    /** A topic chat's topic, a walk's scene. */
    val title: String
    val isActive: Boolean
    val updatedAt: String

    /** The second line: what the person did there. The two strings are the interface's, passed in. */
    fun subtitle(answers: (Int) -> String, walk: (String) -> String): String

    data class Topic(val chat: TopicChatSummary) : ChatHistoryItem {
        override val id get() = chat.id
        override val title get() = chat.topicName
        override val isActive get() = chat.isActive
        override val updatedAt get() = chat.updatedAt
        override fun subtitle(answers: (Int) -> String, walk: (String) -> String) = answers(chat.answers)
    }

    data class Walk(val walk: SceneWalkSummary) : ChatHistoryItem {
        override val id get() = walk.id
        override val title get() = walk.sceneTitle
        override val isActive get() = walk.isActive
        override val updatedAt get() = walk.updatedAt
        override fun subtitle(answers: (Int) -> String, walk: (String) -> String) = walk(this.walk.routeTitle)
    }
}

/**
 * Topic chats and walks, newest first. The two lists use different ISO-8601
 * shapes (with and without fractional seconds), so order by the parsed instant,
 * not the string. Equal instants keep topics before walks, as given.
 */
fun mergedHistory(topics: List<TopicChatSummary>, walks: List<SceneWalkSummary>): List<ChatHistoryItem> =
    (topics.map(ChatHistoryItem::Topic) + walks.map(ChatHistoryItem::Walk))
        .sortedByDescending { instant(it.updatedAt) }

private fun instant(iso: String): Instant = runCatching { Instant.parse(iso) }.getOrDefault(Instant.EPOCH)

/**
 * The walks on the history page. Kept apart from the topic chats' model: a
 * failed read answers false and leaves what is listed, so the topic chats
 * still show.
 */
class ChatHistoryWalks(private val repository: SceneWalking, private val uiLanguage: () -> String) {
    private val _walks = MutableStateFlow<List<SceneWalkSummary>>(emptyList())
    val walks: StateFlow<List<SceneWalkSummary>> = _walks

    /** Gone on the server: a list read before the delete and answered after it must not bring one back. */
    private val deleted = mutableSetOf<String>()

    suspend fun load(): Boolean = try {
        val listed = repository.list(uiLanguage()).walks
        _walks.value = listed.filter { it.id !in deleted }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        false
    }

    /** True when the server deleted it and the row is gone; on a failure the row stays. */
    suspend fun delete(id: String): Boolean = try {
        repository.delete(id)
        deleted += id
        _walks.value = _walks.value.filter { it.id != id }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        false
    }
}
