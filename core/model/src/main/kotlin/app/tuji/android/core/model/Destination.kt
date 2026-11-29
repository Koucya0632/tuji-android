package app.tuji.android.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 地區 — the country a user's 圖鑑, 場面 and 旅遊 belong to (parent repo
 * ADR 0004). It is not the language being learned: two 地區 can share one, so
 * code that decides by place reads this and code that decides by language
 * reads [TargetLanguage]. Decide by 地區 with an exhaustive `when`, never
 * `== JAPAN`, so a new entry is a compile error at every place that has to
 * answer for it. Mirrors tuji-ios `Destination`.
 *
 * The server does not send a 地區 yet. Until it does, it is read off the
 * learning direction, in [LearningDirection.destination] and nowhere else.
 */
@Serializable
enum class Destination {
    @SerialName("japan") JAPAN,
    @SerialName("australia") AUSTRALIA;

    /** The language this 地區's 場面 are spoken in. */
    val language: TargetLanguage
        get() = when (this) {
            JAPAN -> TargetLanguage.JA
            AUSTRALIA -> TargetLanguage.EN
        }
}

val LearningDirection.destination: Destination
    get() = when (this) {
        LearningDirection.ZH_JA -> Destination.JAPAN
        LearningDirection.ZH_EN -> Destination.AUSTRALIA
    }
