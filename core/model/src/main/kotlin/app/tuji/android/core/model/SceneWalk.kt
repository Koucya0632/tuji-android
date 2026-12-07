package app.tuji.android.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * 場面走一遍 — iOS's `SceneWalking.swift`, the wire half (tuji-web `/api/scene-walk`).
 *
 * Moira plays the other person in a 場面 and the learner answers freely. It
 * shares the topic chat's conversation store and request-id rules, so it reuses
 * [ChatTargetText], [ChatOption], [TopicChatOffer] and [TopicChatPending].
 * Every action answers with the whole walk as the server now holds it.
 */

/** What the learner leaned on for one answer. Wire values are the server's. */
@Serializable
enum class WalkSupport(val wire: String) {
    @SerialName("subtitles") Subtitles("subtitles"),
    @SerialName("slow") Slow("slow"),
    @SerialName("example") Example("example"),
    @SerialName("express") Express("express"),
    @SerialName("option") Option("option"),
    @SerialName("again") Again("again"),
}

/** Who Moira plays. A role from a newer server reads as the clerk. */
@Serializable(with = WalkPartnerSerializer::class)
enum class WalkPartner(val wire: String) {
    Clerk("clerk"),
    Staff("staff"),
    Customer("customer"),
    Manager("manager"),
}

object WalkPartnerSerializer : KSerializer<WalkPartner> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("WalkPartner", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): WalkPartner {
        val wire = decoder.decodeString()
        return WalkPartner.entries.firstOrNull { it.wire == wire } ?: WalkPartner.Clerk
    }
    override fun serialize(encoder: Encoder, value: WalkPartner) = encoder.encodeString(value.wire)
}

/**
 * A line's support list, where one value from a newer server is dropped rather
 * than failing the whole walk (the same leniency [ChatMessage.UserTurn] gets by
 * keeping raw strings).
 */
object WalkSupportListSerializer : KSerializer<List<WalkSupport>> {
    private val strings = ListSerializer(String.serializer())
    override val descriptor: SerialDescriptor = strings.descriptor
    override fun deserialize(decoder: Decoder): List<WalkSupport> =
        strings.deserialize(decoder).mapNotNull { wire -> WalkSupport.entries.firstOrNull { it.wire == wire } }
    override fun serialize(encoder: Encoder, value: List<WalkSupport>) = strings.serialize(encoder, value.map { it.wire })
}

/** Where the learner came in from. */
@Serializable
enum class SceneWalkEntry {
    @SerialName("done") Done,
    @SerialName("detail") Detail,
    @SerialName("again") Again,
}

@Serializable
data class SceneWalkTurn(
    val line: ChatTargetText,
    val options: List<ChatOption> = emptyList(),
    val example: ChatTargetText? = null,
    val closing: Boolean = false,
)

@Serializable
data class SceneWalkUserLine(
    val text: String,
    @Serializable(with = WalkSupportListSerializer::class) val support: List<WalkSupport> = emptyList(),
)

@Serializable
data class SceneWalkMessage(
    val id: String,
    /** "ai" or "user". */
    val kind: String,
    val createdAt: String = "",
    val ai: SceneWalkTurn? = null,
    val user: SceneWalkUserLine? = null,
)

@Serializable
data class SceneWalkRecap(
    val listening: List<Listening> = emptyList(),
    val screen: List<Screen> = emptyList(),
) {
    @Serializable
    data class Listening(val questionId: String, val asked: Boolean, val understood: Boolean)

    @Serializable
    data class Screen(val questionId: String, val asked: Boolean)
}

@Serializable
data class SceneWalkSummary(
    val id: String,
    val sceneId: String,
    val sceneTitle: String,
    val routeId: String,
    val routeTitle: String,
    /** "active" or "ended". */
    val status: String,
    val createdAt: String = "",
    val updatedAt: String = "",
    val answers: Int = 0,
    val spent: Int = 0,
) {
    val isActive: Boolean get() = status == "active"
}

/** The walk as the server holds it, and what the last action added. */
@Serializable
data class SceneWalkState(
    val walk: SceneWalkSummary,
    val partner: WalkPartner = WalkPartner.Clerk,
    val intent: String = "",
    val messages: List<SceneWalkMessage> = emptyList(),
    val pending: TopicChatPending? = null,
    /** The walk has no opening yet: the last one failed. */
    val needsOpening: Boolean = false,
    val assistsLeft: Int = 0,
    val offer: TopicChatOffer = TopicChatOffer(),
    val recap: SceneWalkRecap = SceneWalkRecap(),
    val charged: Int? = null,
    val express: ChatTargetText? = null,
    val openingError: String? = null,
)

@Serializable
data class SceneWalkList(val walks: List<SceneWalkSummary> = emptyList(), val offer: TopicChatOffer = TopicChatOffer())

@Serializable
data class SceneWalkStartBody(
    val requestId: String,
    val uiLanguage: String,
    val sceneId: String,
    val sceneRevision: Int,
    val entry: SceneWalkEntry,
    val fresh: Boolean,
)

@Serializable
data class SceneWalkReplyBody(
    val requestId: String,
    val uiLanguage: String,
    val text: String,
    val replyTo: String,
    val support: List<WalkSupport>,
)

@Serializable
data class SceneWalkExpressBody(val requestId: String, val uiLanguage: String, val idea: String)
