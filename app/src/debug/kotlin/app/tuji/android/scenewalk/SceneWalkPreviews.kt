package app.tuji.android.scenewalk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import app.tuji.android.SceneWalkOpen
import app.tuji.android.TujiApplication
import app.tuji.android.core.design.TujiFace
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.ChatOption
import app.tuji.android.core.model.ChatTargetText
import app.tuji.android.core.model.FuriganaSegment
import app.tuji.android.core.model.SceneWalkEntry
import app.tuji.android.core.model.SceneWalkList
import app.tuji.android.core.model.SceneWalkMessage
import app.tuji.android.core.model.SceneWalkRecap
import app.tuji.android.core.model.SceneWalkState
import app.tuji.android.core.model.SceneWalkSummary
import app.tuji.android.core.model.SceneWalkTurn
import app.tuji.android.core.model.SceneWalkUserLine
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.TopicChatOffer
import app.tuji.android.core.model.TopicChatPending
import app.tuji.android.core.model.UiLanguage
import app.tuji.android.core.model.WalkPartner
import app.tuji.android.core.model.WalkSupport
import app.tuji.android.core.model.WordSpeaking
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.core.network.ApiError
import app.tuji.android.core.network.SceneWalking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking

// 場面走一遍 — a walk that answers from memory, for looking at the screen
// without the server or points: the previews below, and SceneWalkDemoActivity.
// Debug builds only. iOS's `SceneWalkPreviews`.

/** The states the screen is checked in. */
internal enum class SceneWalkPreview(val wire: String) {
    Opening("opening"),
    Waiting("waiting"),
    Subtitles("subtitles"),
    Sending("sending"),
    OutOfPoints("outOfPoints"),

    /** An ended walk: the recap, with points for another. */
    Recap("recap"),

    /** The recap of a walk that left the person without points for another: only 回場面. */
    RecapNoPoints("recapNoPoints"),
    ;

    /**
     * A walk on the bundled café 場面, loaded and put in this state. Moira stays
     * quiet. Its work runs unconfined, so the state is there when this returns.
     */
    fun makeModel(speaker: WordSpeaking, catalog: SceneCatalog): SceneWalkModel {
        val repository = PreviewWalks(
            state = when (this) {
                Opening -> PreviewWalks.opening
                Recap -> PreviewWalks.ended(available = 120)
                RecapNoPoints -> PreviewWalks.ended(available = 2)
                else -> PreviewWalks.waiting
            },
            outOfPoints = this == OutOfPoints,
        )
        val model = SceneWalkModel(
            open = SceneWalkOpen.Scene(if (this == Recap || this == RecapNoPoints) "conveyor-sushi" else "cafe", SceneWalkEntry.Done),
            repository = repository,
            speaker = speaker,
            uiLanguage = { "zh-Hant" },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            resolveScene = { catalog.scene(it) },
        )
        runBlocking { model.load() }
        when (this) {
            Opening, Waiting, Recap, RecapNoPoints -> Unit
            Subtitles -> model.toggleSubtitles()
            Sending, OutOfPoints -> {
                model.setDraft("アイスラテのMを、店内で。")
                model.send()
            }
        }
        return model
    }

    companion object {
        fun of(wire: String?): SceneWalkPreview = entries.firstOrNull { it.wire == wire } ?: Waiting
    }
}

/** The screen in one state, 繁中, as iOS's previews are. The stage needs the app, so these draw in a debug build. */
@Composable
internal fun SceneWalkPreviewHost(preview: SceneWalkPreview, onClose: () -> Unit = {}) {
    val voice = remember { MoiraVoice(PreviewSilence) }
    val catalog by (LocalContext.current.applicationContext as TujiApplication).scenes.catalog.collectAsState()
    val model = remember(preview, catalog) { preview.makeModel(voice, catalog) }
    SceneWalkScreen(model, voice, UiLanguage.ZhHant, onClose)
}

@Preview(name = "開場", heightDp = 860)
@Composable
private fun OpeningPreview() = TujiTheme(face = TujiFace.forUiLanguage("zh-Hant")) { SceneWalkPreviewHost(SceneWalkPreview.Opening) }

@Preview(name = "等回答", heightDp = 860)
@Composable
private fun WaitingPreview() = TujiTheme(face = TujiFace.forUiLanguage("zh-Hant")) { SceneWalkPreviewHost(SceneWalkPreview.Waiting) }

@Preview(name = "字幕打開", heightDp = 860)
@Composable
private fun SubtitlesPreview() = TujiTheme(face = TujiFace.forUiLanguage("zh-Hant")) { SceneWalkPreviewHost(SceneWalkPreview.Subtitles) }

@Preview(name = "送出中", heightDp = 860)
@Composable
private fun SendingPreview() = TujiTheme(face = TujiFace.forUiLanguage("zh-Hant")) { SceneWalkPreviewHost(SceneWalkPreview.Sending) }

@Preview(name = "點數不夠", heightDp = 860)
@Composable
private fun OutOfPointsPreview() = TujiTheme(face = TujiFace.forUiLanguage("zh-Hant")) { SceneWalkPreviewHost(SceneWalkPreview.OutOfPoints) }

@Preview(name = "回顧", heightDp = 860)
@Composable
private fun RecapPreview() = TujiTheme(face = TujiFace.forUiLanguage("zh-Hant")) { SceneWalkPreviewHost(SceneWalkPreview.Recap) }

@Preview(name = "回顧，沒有點數", heightDp = 860)
@Composable
private fun RecapNoPointsPreview() = TujiTheme(face = TujiFace.forUiLanguage("zh-Hant")) { SceneWalkPreviewHost(SceneWalkPreview.RecapNoPoints) }

/** Says nothing, and says it at once. */
private object PreviewSilence : WordSpeaking {
    override fun canSpeak(language: TargetLanguage) = false
    override suspend fun speak(text: String, language: TargetLanguage, accent: String) = Unit
    override fun stop() = Unit
}

/** The walk as the server would hold it. A reply hangs as one being written, or is refused for points. */
private class PreviewWalks(private var state: SceneWalkState, private val outOfPoints: Boolean) : SceneWalking {
    override suspend fun list(uiLanguage: String) = SceneWalkList(listOf(state.walk), state.offer)

    override suspend fun start(
        requestId: String,
        uiLanguage: String,
        sceneId: String,
        sceneRevision: Int,
        entry: SceneWalkEntry,
        fresh: Boolean,
    ) = state

    override suspend fun read(id: String, uiLanguage: String) = state
    override suspend fun delete(id: String) = Unit
    override suspend fun opening(id: String, requestId: String, uiLanguage: String) = state

    override suspend fun reply(
        id: String,
        requestId: String,
        uiLanguage: String,
        text: String,
        replyTo: String,
        support: List<WalkSupport>,
    ): SceneWalkState {
        if (outOfPoints) throw ApiError.Http(409, """{"error":"insufficient_credits"}""")
        // As the server does while it writes: the walk says the answer is pending.
        state = state.copy(pending = TopicChatPending(requestId, "reply", text))
        awaitCancellation()
    }

    override suspend fun express(id: String, requestId: String, uiLanguage: String, idea: String) = state
    override suspend fun stop(id: String, requestId: String) = true
    override suspend fun end(id: String, requestId: String, uiLanguage: String) = state.copy(walk = state.walk.copy(status = "ended"))

    // Sample walk content, not interface copy.
    companion object {
        private fun line(text: String, translation: String, furigana: List<FuriganaSegment>? = null) =
            ChatTargetText(text = text, furigana = furigana, translation = translation)

        private fun seg(text: String, ruby: String? = null) = FuriganaSegment(text, ruby)

        private fun option(text: String, translation: String) = ChatOption(label = text, answer = line(text, translation))

        private fun ai(id: String, said: ChatTargetText, options: List<ChatOption>) = SceneWalkMessage(
            id = id,
            kind = "ai",
            createdAt = "2026-12-07T01:00:00.000Z",
            ai = SceneWalkTurn(
                line = said,
                options = options,
                example = line("アイスラテのMサイズを、店内でお願いします。", "麻煩給我冰拿鐵 M 杯，內用。"),
            ),
        )

        private fun walk(answers: Int, spent: Int, messages: List<SceneWalkMessage>) = SceneWalkState(
            walk = SceneWalkSummary(
                id = "walk-preview", sceneId = "cafe", sceneTitle = "咖啡廳", routeId = "main", routeTitle = "內用冰拿鐵",
                status = "active", answers = answers, spent = spent,
            ),
            partner = WalkPartner.Clerk,
            intent = "在店裡喝一杯冰拿鐵，M 杯，不加奶精和糖漿。",
            messages = messages,
            assistsLeft = 2,
            offer = TopicChatOffer(minPoints = 1, maxPoints = 5, available = 120),
        )

        private val first = ai(
            "a1",
            line(
                "いらっしゃいませ。店内でお召し上がりですか？",
                "歡迎光臨。在店裡用嗎？",
                listOf(seg("いらっしゃいませ。"), seg("店内", "てんない"), seg("でお"), seg("召", "め"), seg("し"), seg("上", "あ"), seg("がりですか？")),
            ),
            listOf(
                option("持ち帰りでお願いします。", "麻煩外帶。"),
                option("はい、店内で。", "對，在店裡用。"),
                option("袋は大丈夫です。", "不用袋子。"),
            ),
        )

        /** A walk the server has ended, on the 場面 that has both kinds of 問句. */
        fun ended(available: Int): SceneWalkState {
            val over = waiting
            return over.copy(
                walk = over.walk.copy(sceneId = "conveyor-sushi", sceneTitle = "迴轉壽司", status = "ended"),
                offer = over.offer.copy(available = available),
                recap = SceneWalkRecap(
                    listening = listOf(
                        SceneWalkRecap.Listening("conveyor-sushi.number-called", asked = true, understood = true),
                        SceneWalkRecap.Listening("conveyor-sushi.self-serve-tea", asked = true, understood = false),
                        SceneWalkRecap.Listening("conveyor-sushi.order-arriving", asked = false, understood = false),
                    ),
                    screen = listOf(
                        SceneWalkRecap.Screen("conveyor-sushi.reception", asked = true),
                        SceneWalkRecap.Screen("conveyor-sushi.checkout", asked = false),
                    ),
                ),
            )
        }

        val opening = walk(answers = 0, spent = 2, messages = listOf(first))

        val waiting = walk(
            answers = 1,
            spent = 5,
            messages = listOf(
                first,
                SceneWalkMessage(
                    id = "u1",
                    kind = "user",
                    createdAt = "2026-12-07T01:01:00.000Z",
                    user = SceneWalkUserLine("はい、店内で。", listOf(WalkSupport.Option)),
                ),
                ai(
                    "a2",
                    line(
                        "ご注文はお決まりですか？",
                        "決定好要點什麼了嗎？",
                        listOf(seg("ご"), seg("注文", "ちゅうもん"), seg("はお"), seg("決", "き"), seg("まりですか？")),
                    ),
                    listOf(
                        option("ホットコーヒーをください。", "請給我熱咖啡。"),
                        option("アイスラテのMをください。", "請給我冰拿鐵 M 杯。"),
                        option("トイレはどこですか？", "廁所在哪裡？"),
                    ),
                ),
            ),
        )
    }
}
