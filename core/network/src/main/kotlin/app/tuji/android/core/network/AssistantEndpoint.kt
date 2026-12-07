package app.tuji.android.core.network

/**
 * 助手's routes — iOS's `vocabulary*` and `creditLedger` endpoint cases.
 *
 * Every one is private and fresh: an offer carries the caller's balance, and a
 * record is somebody's own card. Generating waits on a model call, so it gets
 * the slow timeout.
 */
sealed class AssistantEndpoint(override val descriptor: EndpointDescriptor) : Endpoint {

    /** 點數明細: one page of the ledger, newest first, with the wallet as of the read. */
    data object CreditLedger : AssistantEndpoint(EndpointDescriptor("/api/credits/ledger", policy = EndpointPolicy.PrivateFresh))

    data object VocabularyOffer : AssistantEndpoint(EndpointDescriptor("/api/assistant/vocabulary", policy = EndpointPolicy.PrivateFresh))

    data object VocabularyGenerate : AssistantEndpoint(
        EndpointDescriptor("/api/assistant/vocabulary", policy = EndpointPolicy.PrivateFreshSlow),
    )

    data class VocabularyRecord(val id: String) : AssistantEndpoint(
        EndpointDescriptor("/api/assistant/vocabulary/records/$id", policy = EndpointPolicy.PrivateFresh),
    )

    data class VocabularyRecords(val learning: String, val favorite: Boolean, val cursor: String?) : AssistantEndpoint(
        EndpointDescriptor(
            "/api/assistant/vocabulary/records",
            query = listOf("learningDirection" to learning, "favorite" to favorite.toString()) +
                listOfNotNull(cursor?.let { "cursor" to it }),
            policy = EndpointPolicy.PrivateFresh,
        ),
    )

    data object GrammarOffer : AssistantEndpoint(EndpointDescriptor("/api/assistant/grammar", policy = EndpointPolicy.PrivateFresh))

    /** A practice set is written in one model call that can run past a minute. */
    data object GrammarGenerate : AssistantEndpoint(
        EndpointDescriptor(
            "/api/assistant/grammar",
            policy = EndpointPolicy(CachePolicy.ReloadIgnoringCache, timeoutMillis = 130_000),
        ),
    )

    data class GrammarRecord(val id: String) : AssistantEndpoint(
        EndpointDescriptor("/api/assistant/grammar/records/$id", policy = EndpointPolicy.PrivateFresh),
    )

    data class GrammarRecords(val learning: String, val favorite: Boolean, val mode: String?, val cursor: String?) :
        AssistantEndpoint(
            EndpointDescriptor(
                "/api/assistant/grammar/records",
                query = listOf("learningDirection" to learning, "favorite" to favorite.toString()) +
                    listOfNotNull(mode?.let { "mode" to it }, cursor?.let { "cursor" to it }),
                policy = EndpointPolicy.PrivateFresh,
            ),
        )

    /** 情境故事's choices, labelled in [uiLanguage], with the price range and balance. */
    data class StoryOffer(val uiLanguage: String) : AssistantEndpoint(
        EndpointDescriptor("/api/assistant/story", query = listOf("uiLanguage" to uiLanguage), policy = EndpointPolicy.PrivateFresh),
    )

    /** A model call writing a whole scene: up to tens of seconds. */
    data object Story : AssistantEndpoint(EndpointDescriptor("/api/assistant/story", policy = EndpointPolicy.PrivateFreshSlow))

    /** 對話紀錄 in one learning direction, and which one to continue. */
    data class TopicChats(val learning: String, val uiLanguage: String) : AssistantEndpoint(
        EndpointDescriptor(
            "/api/topic-chat",
            query = listOf("learningDirection" to learning, "uiLanguage" to uiLanguage),
            policy = EndpointPolicy.PrivateFresh,
        ),
    )

    /** Writes the opening: one model call. */
    data object TopicChatStart : AssistantEndpoint(EndpointDescriptor("/api/topic-chat", policy = EndpointPolicy.PrivateFreshSlow))

    data class TopicChat(val id: String, val uiLanguage: String?) : AssistantEndpoint(
        EndpointDescriptor(
            "/api/topic-chat/$id",
            query = listOfNotNull(uiLanguage?.let { "uiLanguage" to it }),
            policy = EndpointPolicy.PrivateFresh,
        ),
    )

    data class TopicChatAction(val id: String, val action: String) : AssistantEndpoint(
        EndpointDescriptor("/api/topic-chat/$id/$action", policy = EndpointPolicy.PrivateFreshSlow),
    )

    /** 場面走一遍's records and the price range, labelled in [uiLanguage]. */
    data class SceneWalks(val uiLanguage: String) : AssistantEndpoint(
        EndpointDescriptor("/api/scene-walk", query = listOf("uiLanguage" to uiLanguage), policy = EndpointPolicy.PrivateFresh),
    )

    /** Starting a walk waits on a model call (the opening). */
    data object SceneWalkStart : AssistantEndpoint(EndpointDescriptor("/api/scene-walk", policy = EndpointPolicy.PrivateFreshSlow))

    /** One walk: GET reads it, DELETE removes it. */
    data class SceneWalk(val id: String, val uiLanguage: String?) : AssistantEndpoint(
        EndpointDescriptor(
            "/api/scene-walk/$id",
            query = listOfNotNull(uiLanguage?.let { "uiLanguage" to it }),
            policy = EndpointPolicy.PrivateFresh,
        ),
    )

    /** opening / reply / express / stop / end: each writes a turn with a model call. */
    data class SceneWalkAction(val id: String, val action: String) : AssistantEndpoint(
        EndpointDescriptor("/api/scene-walk/$id/$action", policy = EndpointPolicy.PrivateFreshSlow),
    )
}
