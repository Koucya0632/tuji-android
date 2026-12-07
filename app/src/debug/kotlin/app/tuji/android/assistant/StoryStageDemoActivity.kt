package app.tuji.android.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import app.tuji.android.core.design.MascotPose
import app.tuji.android.core.design.TujiType
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.tuji.android.R
import app.tuji.android.TujiApplication
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiFace
import app.tuji.android.core.design.TujiNavBar
import app.tuji.android.core.design.TujiTheme
import app.tuji.android.core.model.FuriganaSegment
import app.tuji.android.core.model.Story
import app.tuji.android.core.model.TargetLanguage
import app.tuji.android.core.model.Word
import app.tuji.android.rememberDeviceLanguage

/**
 * A finished story at a chosen place, for looking at the stage without
 * spending points — iOS's `StoryStageDemo`. Debug builds only:
 *
 *     adb shell am start -n app.tuji.android.debug/app.tuji.android.assistant.StoryStageDemoActivity --es scene office
 *
 * Wrapped in the same nav bar as `StoryScreen`, so the stage gets the height it
 * has in the real flow.
 *
 * `--es stage trio` shows `ConversationStage` on the cafe, the konbini register
 * and the post office, as iOS's preview does; `--es stage <photo name>` (say
 * `scene-bg-hair-salon`) shows one backdrop full height, so every one can be
 * looked at in turn; `--es stage grid` shows them all, small. Add
 * `--ez front true` to stand her in front instead of behind the counter.
 */
class StoryStageDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val scene = intent.getStringExtra("scene") ?: "supermarket"
        val stage = intent.getStringExtra("stage")
        val behind = !intent.getBooleanExtra("front", false)
        val speech = (application as TujiApplication).speech
        setContent {
            TujiTheme(face = TujiFace.forUiLanguage(rememberDeviceLanguage().wire)) {
                if (stage != null) {
                    ConversationStageDemo(stage, behind)
                    return@TujiTheme
                }
                Column(Modifier.fillMaxSize().background(TujiColor.Paper).safeDrawingPadding()) {
                    TujiNavBar(
                        onLeading = ::finish,
                        leadingLabel = stringResource(R.string.atlas_back),
                        title = stringResource(R.string.assistant_feature_story),
                        showsRule = true,
                    )
                    StoryStage(
                        story = STORY,
                        sceneId = scene,
                        language = TargetLanguage.JA,
                        picked = PICKED,
                        writing = StoryBuilderModel.Writing.Idle,
                        speech = speech,
                        accent = "",
                        onOpenWord = {},
                        onClose = ::finish,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** Every photo the stage can stand Moira in, cropped ones first, then those with no counter. */
private val BACKDROPS = listOf(
    "bg-konbini-register", "scene-bg-cafe", "scene-bg-izakaya", "scene-bg-conveyor-sushi", "scene-bg-airport-check-in",
    "scene-bg-car-rental", "scene-bg-station-ticket-office", "scene-bg-hotel-check-in", "scene-bg-ryokan",
    "scene-bg-drugstore-checkout", "scene-bg-electronics-store", "scene-bg-department-tax-refund",
    "scene-bg-post-office", "scene-bg-hair-salon",
    "scene-bg-fast-food", "scene-bg-ramen-shop", "scene-bg-taxi", "scene-bg-clothing-store",
    "story-restaurant-entrance", "story-restaurant-checkout", "story-restaurant-dining",
)

@Composable
private fun ConversationStageDemo(which: String, behind: Boolean) {
    val tag = "店員 · Moira"
    Column(Modifier.fillMaxSize().background(TujiColor.Paper)) {
        when (which) {
            "trio" -> {
                ConversationStage("scene-bg-cafe", MascotPose.Wave, tag, behind, Modifier.fillMaxWidth().aspectRatio(1.1f)) {
                    Text("いらっしゃいませ。ご注文は？", style = TujiType.h3, color = TujiColor.Ink)
                }
                ConversationStage("bg-konbini-register", MascotPose.Think, tag, behind, Modifier.fillMaxWidth().aspectRatio(1.1f)) {
                    Text("ポイントカードはお持ちですか？", style = TujiType.h3, color = TujiColor.Ink)
                }
                ConversationStage("scene-bg-post-office", MascotPose.Cheer, "職員 · Moira", behind, Modifier.fillMaxWidth().aspectRatio(1.1f)) {
                    Text("ありがとうございました。", style = TujiType.h3, color = TujiColor.Ink)
                }
            }
            "grid" -> BACKDROPS.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { name ->
                        ConversationStage(name, MascotPose.Wave, "Moira", behind, Modifier.weight(1f).aspectRatio(1.1f)) {
                            Text(name.removePrefix("scene-bg-"), style = TujiType.label, color = TujiColor.Ink)
                        }
                    }
                }
            }
            else -> ConversationStage(which, MascotPose.Wave, tag, behind, Modifier.fillMaxWidth().aspectRatio(1.1f)) {
                Text("いらっしゃいませ。ご注文は？", style = TujiType.h3, color = TujiColor.Ink)
            }
        }
    }
}

private fun line(speaker: Story.Speaker, text: String, ruby: List<Pair<String, String?>>?, translation: String?) =
    Story.Segment(
        speaker = speaker,
        text = text,
        furigana = ruby?.map { FuriganaSegment(it.first, it.second) },
        translation = translation,
    )

// Sample story content, not interface copy.
private val STORY = Story(
    title = "和Moira一起買蘋果",
    intro = "你和Moira走進超市，在水果區看到一籃紅色的蘋果。你想買一些回家，Moira陪你一起挑選。",
    segments = listOf(
        line(
            Story.Speaker.Cat,
            "このりんご、美味しそうですね。",
            listOf("この" to null, "りんご" to null, "、" to null, "美味" to "おい", "しそうですね。" to null),
            "這個蘋果看起來很好吃呢。",
        ),
        line(Story.Speaker.You, "いくつ買いますか。", listOf("いくつ" to null, "買" to "か", "いますか。" to null), "要買幾個？"),
        line(Story.Speaker.Narrator, "Moira 拿起一顆蘋果，仔細看了看。", null, null),
        line(Story.Speaker.Cat, "三つ買いましょう。", listOf("三" to "みっ", "つ" to null, "買" to "か", "いましょう。" to null), "買三個吧。"),
        line(Story.Speaker.You, "はい、そうしましょう。", null, "好，就這麼辦。"),
    ),
)

private val PICKED = listOf(
    Word(id = "demo-ringo", word = "りんご", chinese = "蘋果", targetLanguage = TargetLanguage.JA),
    Word(id = "demo-kau", word = "買う", chinese = "買", targetLanguage = TargetLanguage.JA, reading = "かう"),
)
