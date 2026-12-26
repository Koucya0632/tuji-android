package app.tuji.android.core.network

import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** One anonymous session per process that actually opens an Activity. No account or device id. */
class AppAnalytics(private val api: TujiApiClient, private val scope: CoroutineScope) {
    private val opened = AtomicBoolean(false)
    private val sessionId = UUID.randomUUID().toString()

    /** Activity recreation and sign-in returns keep the same session. Background workers don't count. */
    fun appOpened() {
        if (!opened.compareAndSet(false, true)) return
        send("app_open")
    }

    /** 分享 App was tapped — iOS's `share_app`. Every tap counts; nothing says whether a share went out. */
    fun shareApp() = send("share_app")

    /**
     * 場面走一遍's entry row, [type] one of `scene_walk_done_shown`, `scene_walk_done_tapped`,
     * `scene_walk_detail_shown`, `scene_walk_detail_tapped`; the category is the 場面's id.
     */
    fun sceneWalk(type: String, sceneId: String) = send(type, category = sceneId)

    /** 場面練習: a pass began, or reached its 完成頁; the category is the 場面's id. */
    fun scenePractice(sceneId: String, completed: Boolean) =
        send(if (completed) "scene_practice_complete" else "scene_practice_start", category = sceneId)

    private fun send(type: String, category: String? = null) {
        scope.launch {
            try {
                api.post<Map<String, Boolean>>(Endpoint.Events, AppOpenEvent(sessionId, type = type, platform = "android", category = category))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best effort: a rejected event or offline launch must never block the app.
            }
        }
    }
}

@Serializable
internal data class AppOpenEvent(
    val sessionId: String,
    val type: String,
    val platform: String,
    /** Left out of the body when null (`explicitNulls = false`), so the other events are unchanged. */
    val category: String? = null,
)
