package app.tuji.android.core.network

import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.SceneWalkExpressBody
import app.tuji.android.core.model.SceneWalkList
import app.tuji.android.core.model.SceneWalkReplyBody
import app.tuji.android.core.model.SceneWalkStartBody
import app.tuji.android.core.model.SceneWalkState
import app.tuji.android.core.model.WalkSupport
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * 場面走一遍's calls — iOS's `SceneWalking`. Every generation carries a request
 * id made by the caller; sending the same id again never makes a second
 * message or a second charge.
 */
interface SceneWalking {
    suspend fun list(uiLanguage: String): SceneWalkList
    suspend fun start(requestId: String, uiLanguage: String, sceneId: String, sceneRevision: Int, entry: SceneWalkEntry, fresh: Boolean): SceneWalkState
    suspend fun read(id: String, uiLanguage: String): SceneWalkState
    suspend fun delete(id: String)
    suspend fun opening(id: String, requestId: String, uiLanguage: String): SceneWalkState
    suspend fun reply(id: String, requestId: String, uiLanguage: String, text: String, replyTo: String, support: List<WalkSupport>): SceneWalkState
    suspend fun express(id: String, requestId: String, uiLanguage: String, idea: String): SceneWalkState
    /** True when the server stopped it; false when it had already landed or failed. */
    suspend fun stop(id: String, requestId: String): Boolean
    suspend fun end(id: String, requestId: String, uiLanguage: String): SceneWalkState
}

class SceneWalkRepository(private val api: TujiApiClient) : SceneWalking {
    override suspend fun list(uiLanguage: String): SceneWalkList = api.get(AssistantEndpoint.SceneWalks(uiLanguage))

    override suspend fun start(
        requestId: String,
        uiLanguage: String,
        sceneId: String,
        sceneRevision: Int,
        entry: SceneWalkEntry,
        fresh: Boolean,
    ): SceneWalkState =
        api.post(AssistantEndpoint.SceneWalkStart, SceneWalkStartBody(requestId, uiLanguage, sceneId, sceneRevision, entry, fresh))

    override suspend fun read(id: String, uiLanguage: String): SceneWalkState = api.get(AssistantEndpoint.SceneWalk(id, uiLanguage))

    override suspend fun delete(id: String) {
        api.delete<JsonElement>(AssistantEndpoint.SceneWalk(id, null))
    }

    override suspend fun opening(id: String, requestId: String, uiLanguage: String): SceneWalkState =
        api.post(AssistantEndpoint.SceneWalkAction(id, "opening"), OpeningBody(requestId, uiLanguage))

    override suspend fun reply(
        id: String,
        requestId: String,
        uiLanguage: String,
        text: String,
        replyTo: String,
        support: List<WalkSupport>,
    ): SceneWalkState =
        api.post(AssistantEndpoint.SceneWalkAction(id, "reply"), SceneWalkReplyBody(requestId, uiLanguage, text, replyTo, support))

    override suspend fun express(id: String, requestId: String, uiLanguage: String, idea: String): SceneWalkState =
        api.post(AssistantEndpoint.SceneWalkAction(id, "express"), SceneWalkExpressBody(requestId, uiLanguage, idea))

    override suspend fun stop(id: String, requestId: String): Boolean =
        api.post<Stopped>(AssistantEndpoint.SceneWalkAction(id, "stop"), StopBody(requestId)).stopped

    override suspend fun end(id: String, requestId: String, uiLanguage: String): SceneWalkState =
        api.post(AssistantEndpoint.SceneWalkAction(id, "end"), OpeningBody(requestId, uiLanguage))

    @Serializable private data class OpeningBody(val requestId: String, val uiLanguage: String)
    @Serializable private data class StopBody(val requestId: String)
    @Serializable private data class Stopped(val stopped: Boolean)
}
