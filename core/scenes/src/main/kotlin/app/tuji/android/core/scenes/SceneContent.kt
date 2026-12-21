package app.tuji.android.core.scenes

import app.tuji.android.core.model.Destination
import app.tuji.android.core.model.UiLanguage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

// 場面練習's content, decoded from the bundled `assets/scenes/<id>.json` — the
// same files tuji-ios ships. The JSON is shared with the audio pipeline, so
// its shape is flat: a phrasing carries `text`, `voice` and `audio` side by
// side, each nullable. Decoding folds those three into one optional
// `SpokenLine`, so "a voice with no text" fails to load instead of reaching a
// screen that would have to guess.

@JvmInline @Serializable
value class SceneId(val raw: String)

@JvmInline @Serializable
value class SceneQuestionId(val raw: String)

@JvmInline @Serializable
value class PhrasingId(val raw: String)

/**
 * Copy written for the content languages. A Japanese interface reads the
 * English: nobody using Tuji in Japanese is learning to understand a Japanese
 * clerk. Australian 場面 are explained in Chinese only, so an English or
 * Japanese interface reads their 繁中.
 */
@Serializable
data class LocalizedText(
    @SerialName("zh-Hant") val zhHant: String,
    @SerialName("zh-Hans") val zhHans: String,
    val en: String? = null,
) {
    fun resolved(language: UiLanguage): String = when (language) {
        UiLanguage.ZhHant -> zhHant
        UiLanguage.ZhHans -> zhHans
        UiLanguage.En, UiLanguage.Ja -> en ?: zhHant
    }

    /** Every language written. */
    val all: List<String> get() = listOfNotNull(zhHant, zhHans, en)
}

/** 客群: who a 場面 is for, by the ids the 主題組合 use. */
@Serializable
enum class SceneAudience {
    @SerialName("student") Student,
    @SerialName("working-holiday") WorkingHoliday,
    @SerialName("travel") Travel,
}

/** Each 場面 is made once for one 客群 and may be tagged as also useful to others. */
@Serializable
data class SceneAudiences(val primary: SceneAudience, val also: List<SceneAudience> = emptyList())

@Serializable
enum class SceneAccess {
    @SerialName("free") Free,
    @SerialName("lifetime") Lifetime,
}

@Serializable
data class PracticeScene(
    val schemaVersion: Int,
    val id: SceneId,
    val revision: Int,
    /**
     * The 地區 it happens in. Its lines are in that 地區's language and its
     * `wordIds` name that 地區's 圖鑑, so only a learner there is offered it.
     */
    val destination: Destination,
    val audience: SceneAudiences,
    val access: SceneAccess,
    val title: LocalizedText,
    val summary: LocalizedText,
    val questions: List<SceneQuestion>,
    /** The immersive staging. A scene without one keeps the plain practice screen. */
    val stage: SceneStage? = null,
    /**
     * Every line this scene says, split into words, keyed by the line's exact
     * text so a phrasing, a 回應 and a reply share one entry.
     */
    @SerialName("gloss") val glossTable: Map<String, List<GlossToken>>? = null,
    /** Where its clips and photos are; set from the 場面檔 a downloaded one came in. */
    @Transient val media: SceneMedia = SceneMedia.Bundled,
) {
    init {
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Lifeguard } }) {
            "lifeguard speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Customer } }) {
            "customer speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Manager } }) {
            "manager speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Supervisor } }) {
            "supervisor speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Guest } }) {
            "guest speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Tutor } }) {
            "tutor speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.HeadTenant } }) {
            "headTenant speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Coworker } }) {
            "coworker speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.StationStaff } }) {
            "stationStaff speaker requires schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Driver || it.speaker == Phrasing.Speaker.Announcement } }) {
            "driver and announcement speakers require schema 4"
        }
        if (schemaVersion != 4) require(questions.all { q -> q.phrasings.none { it.speaker == Phrasing.Speaker.Teacher || it.speaker == Phrasing.Speaker.SeniorColleague } }) {
            "teacher and seniorColleague speakers require schema 4"
        }
        require(questions.all { q -> q.phrasings.all { phrasing ->
            val screen = phrasing.screen
            if (screen == null) true else if (screen.interaction == null) screen.choiceOrder == null
            else if (screen.interaction == ScreenMock.Interaction.ContextOnly) {
                val ids = q.choices.map { it.id }
                schemaVersion == 4 && q.kind == SceneQuestion.Kind.Listening &&
                    stage?.steps?.get(q.id.raw) == null && screen.choiceOrder == null &&
                    screen.heading.isNotBlank() && (screen.detail == null || screen.detail.isNotBlank()) &&
                    ids.isNotEmpty() && ids.all { it.isNotBlank() } && ids.distinct().size == ids.size &&
                    q.choices.count { it.correct } == 1 && screen.buttons.size == ids.size &&
                    screen.buttons.all { it.choiceId.isNotBlank() && it.text.isNotBlank() } &&
                    screen.buttons.map { it.choiceId }.distinct().size == ids.size &&
                    screen.buttons.map { it.choiceId }.toSet() == ids.toSet()
            } else schemaVersion == 4 && q.kind == SceneQuestion.Kind.Screen &&
                stage?.steps?.get(q.id.raw)?.machine == null &&
                screen.heading.isNotBlank() && (screen.detail == null || screen.detail.isNotBlank()) &&
                screen.buttons.isEmpty() && q.choices.isNotEmpty() &&
                q.choices.map { it.id }.all { it.isNotBlank() } &&
                q.choices.map { it.id }.distinct().size == q.choices.size &&
                q.choices.count { it.correct } == 1 &&
                q.choices.all { it.text.all.all { value -> value.isNotBlank() } &&
                    (destination != Destination.JAPAN || !it.text.en.isNullOrBlank()) } &&
                screen.choiceOrder?.let { order -> order.size == q.choices.size && order.distinct().size == order.size &&
                    order.toSet() == q.choices.map { it.id }.toSet() } == true
        } }) { "invalid read-only screen interaction or choice order" }
        require(questions.all { q ->
            val answer = q.response.answer
            answer == null || (schemaVersion == 4 && q.kind == SceneQuestion.Kind.Screen &&
                q.wordReveal == SceneQuestion.WordReveal.AfterResolution && q.beforeQuestion != null &&
                q.phrasings.isNotEmpty() && q.phrasings.all { it.screen?.interaction == ScreenMock.Interaction.ReadOnly } &&
                q.choices.count { it.correct } == 1 && q.choices.single { it.correct }.text == answer &&
                answer.all.all { it.isNotBlank() } && (destination != Destination.JAPAN || !answer.en.isNullOrBlank()))
        }) { "answer requires protected read-only schema 4 and the exact correct choice" }
        if (schemaVersion == 3) require(questions.all { it.response.action == null }) { "schema 3 does not support action responses" }
        if (schemaVersion != 4) require(questions.all { it.safetyAfterAttempt == null }) { "safetyAfterAttempt requires schema 4" }
        if (schemaVersion != 4) require(questions.all { it.wordReveal == null }) { "wordReveal requires schema 4" }
        if (schemaVersion == 4) require(questions.all { q ->
            !q.hasProtectedWords || q.kind != SceneQuestion.Kind.Screen || q.beforeQuestion != null
        }) { "protected screen requires beforeQuestion" }
        if (schemaVersion != 4) require(questions.all { it.beforeQuestion == null }) { "beforeQuestion requires schema 4" }
        if (schemaVersion == 4) require(questions.all { q ->
            val response = q.response
            if (response.answer != null) response.text.isEmpty() && response.clip == null && response.action == null
            else if (response.action != null) response.text.isEmpty() && response.clip == null && response.action.all.all { it.isNotBlank() } &&
                (destination != Destination.JAPAN || !response.action.en.isNullOrBlank())
            else response.text.isNotBlank()
        }) { "schema 4 response must be nonempty text or a localized action" }
        if (schemaVersion == 4) require(questions.all { q ->
            q.safetyAfterAttempt?.let { text -> text.all.all { it.isNotBlank() } &&
                (destination != Destination.JAPAN || !text.en.isNullOrBlank()) } ?: true
        }) { "schema 4 safetyAfterAttempt must be localized and nonempty" }
        if (schemaVersion == 4) require(questions.all { q ->
            q.beforeQuestion?.let { text -> text.all.all { it.isNotBlank() } &&
                (destination != Destination.JAPAN || !text.en.isNullOrBlank()) } ?: true
        }) { "schema 4 beforeQuestion must be localized and nonempty" }
    }

    fun stageStep(question: SceneQuestionId): StageStep? = stage?.steps?.get(question.raw)

    /** The words of `line`, when they are written and add up to it exactly. */
    fun gloss(line: String): List<GlossToken>? =
        glossTable?.get(line)?.takeIf { tokens -> tokens.joinToString("") { it.t } == line }
}

/**
 * One piece of a glossed line. A piece with no meaning (a particle,
 * punctuation) is glue between the words and cannot be tapped.
 */
@Serializable
data class GlossToken(
    val t: String,
    /** The reading in kana, when the piece has kanji. */
    val r: String? = null,
    val m: LocalizedText? = null,
)

@Serializable
data class SceneQuestion(
    val id: SceneQuestionId,
    val kind: Kind,
    val goal: LocalizedText,
    val phrasings: List<Phrasing>,
    val choices: List<SceneChoice>,
    val response: SceneResponse,
    val explanation: LocalizedText,
    val wordIds: List<String>,
    /** Protected vocabulary is visible only after this attempt is correctly resolved. */
    val wordReveal: WordReveal? = null,
    /** Safety guidance shown only after an actual answer attempt. */
    val safetyAfterAttempt: LocalizedText? = null,
    /** Reviewed context shown before this question, without revealing the answer. */
    val beforeQuestion: LocalizedText? = null,
) {
    @Serializable
    enum class WordReveal { @SerialName("afterResolution") AfterResolution }

    val hasProtectedWords: Boolean get() = wordReveal == WordReveal.AfterResolution
    val hasContextScreen: Boolean get() = phrasings.any { it.screen?.interaction == ScreenMock.Interaction.ContextOnly }
    /** No version-bound correct-answer proof exists for previews and reverse links. */
    val hasProtectedPreview: Boolean get() = hasProtectedWords || hasContextScreen
    val publicWordIds: List<String> get() = if (hasProtectedPreview) emptyList() else wordIds
    val showInLookAhead: Boolean get() = !hasProtectedPreview

    @Serializable
    enum class Kind {
        /** Play a phrasing, pick what it means. */
        @SerialName("listening") Listening,

        /** Look at a register or ordering screen, tap the button to press. */
        @SerialName("screen") Screen,
    }

    /** The one phrasing first practice uses. */
    val firstPhrasing: Phrasing? get() = phrasings.firstOrNull { it.role == Phrasing.Role.First }

    fun phrasing(id: PhrasingId): Phrasing? = phrasings.firstOrNull { it.id == id }

    val correctChoice: SceneChoice? get() = choices.firstOrNull { it.correct }

    /** What the question means, in the user's language. */
    val meaning: LocalizedText? get() = if (kind == Kind.Listening) correctChoice?.text else beforeQuestion ?: goal

    private val firstThenReview: List<Phrasing>
        get() = phrasings.filter { it.role == Phrasing.Role.First } + phrasings.filter { it.role == Phrasing.Role.Review }

    /** Who asks it as 進店前看一眼 shows it: whoever speaks the look line. */
    val lookSpeaker: Phrasing.Speaker
        get() = firstThenReview.firstOrNull { it.spoken != null }?.speaker ?: Phrasing.Speaker.Screen

    /**
     * The line 進店前看一眼 shows and plays: the first practice's, or for a
     * screen with nothing said over it, the first phrasing that does speak.
     */
    val lookLine: SpokenLine? get() = firstThenReview.firstNotNullOfOrNull { it.spoken }

    /** The choices in the order one phrasing shows them. */
    fun choices(phrasing: PhrasingId): List<SceneChoice> = mixed(choices, phrasing) { it.id }
}

/** One recorded line: what is said, by which TTS voice, in which bundled file. */
data class SpokenLine(val text: String, val voice: String, val audio: String)

@Serializable(with = PhrasingSerializer::class)
data class Phrasing(
    val id: PhrasingId,
    val role: Role,
    val speaker: Speaker,
    val speed: Speed,
    val ambience: Boolean,
    /** Null only for a screen shown with nothing said over it. */
    val spoken: SpokenLine?,
    val screen: ScreenMock?,
) {
    @Serializable
    enum class Role { @SerialName("first") First, @SerialName("review") Review }

    @Serializable
    enum class Speaker {
        @SerialName("clerk") Clerk,

        /** Counter staff who are not shop clerks, such as at a post office (職員). */
        @SerialName("staff") Staff,
        @SerialName("lifeguard") Lifeguard,
        @SerialName("customer") Customer,
        @SerialName("manager") Manager,
        @SerialName("supervisor") Supervisor,
        @SerialName("guest") Guest,
        @SerialName("tutor") Tutor,
        @SerialName("headTenant") HeadTenant,
        @SerialName("coworker") Coworker,
        @SerialName("stationStaff") StationStaff,
        @SerialName("driver") Driver,
        @SerialName("announcement") Announcement,
        @SerialName("teacher") Teacher,
        @SerialName("seniorColleague") SeniorColleague,
        @SerialName("register") Register,
        @SerialName("screen") Screen,
    }

    @Serializable
    enum class Speed { @SerialName("normal") Normal, @SerialName("fast") Fast }

    /** Review prefers these: the version furthest from the clear first practice. */
    val isHardest: Boolean get() = speed == Speed.Fast && ambience
}

@Serializable
data class SceneChoice(
    /** Unique within its question; on a screen question it also names its button. */
    val id: String,
    val text: LocalizedText,
    val correct: Boolean,
)

@Serializable(with = SceneResponseSerializer::class)
data class SceneResponse(
    /** What to say, or the label of the button to press. */
    val text: String,
    /** Null when the answer is a button press with nothing to say. */
    val clip: Clip?,
    /** Localized instruction; no speech or real-world completion implied. */
    val action: LocalizedText? = null,
    val answer: LocalizedText? = null,
) {
    data class Clip(val audio: String, val voice: String)
}

/**
 * The register or ordering screen a screen question shows, as the scene JSON
 * writes it. Each button names the question's choice it answers.
 */
@Serializable
data class ScreenMock(
    /** What the screen says across its top, in the place's language as the machine would. */
    val heading: String,
    /** A line under the heading, such as the total. */
    val detail: String? = null,
    /** In the order the screen lays them out. */
    val buttons: List<Button>,
    val interaction: Interaction? = null,
    val choiceOrder: List<String>? = null,
) {
    @Serializable
    enum class Interaction { @SerialName("read-only") ReadOnly, @SerialName("context-only") ContextOnly }

    @Serializable
    data class Button(val choiceId: String, val text: String)

    fun label(choiceId: String): String? = buttons.firstOrNull { it.choiceId == choiceId }?.text
}
