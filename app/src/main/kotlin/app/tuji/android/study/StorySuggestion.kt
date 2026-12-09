package app.tuji.android.study

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tuji.android.R
import app.tuji.android.assistant.AssistantOfferCache
import app.tuji.android.assistant.StoryBuilderModel
import app.tuji.android.assistant.StoryOfferCache
import app.tuji.android.core.design.TujiColor
import app.tuji.android.core.design.TujiGlyph
import app.tuji.android.core.design.TujiSpace
import app.tuji.android.core.design.TujiType
import app.tuji.android.core.design.tujiClickable
import app.tuji.android.core.model.StoryOffer
import app.tuji.android.core.model.StudyQueueWord
import app.tuji.android.core.model.Word

/**
 * 故事推薦 — the row on a 學新字 or 複習 完成頁 that takes this session's words
 * into 情境故事 (docs/STORY_SUGGESTION_DECISIONS.md in the parent repo). iOS's
 * `StorySuggestion`.
 *
 * It is there only when a story can be started now: the offer was read this
 * launch and its balance covers what a story needs to start. Nobody is sent to
 * 付費頁 from here. An account without points sees nothing, which is also how a
 * free account starts seeing it once 試用點數 is switched on, with no release.
 *
 * Tapping it ends the session: the study gives way to 情境故事 on the same
 * stack ([app.tuji.android.PageNav.replace]), so back goes where 完成 would
 * have gone. Only the words are picked in advance; the place, the situation
 * and the difficulty are still the person's, and only the button that says
 * what it costs spends anything.
 */
object StorySuggestion {

    /** What the row offers: the words it picked and the price range it says. */
    data class Offer(val wordIds: List<String>, val minPoints: Int, val maxPoints: Int)

    /**
     * Missed words first, most misses first and ties in session order, then the
     * rest in session order, leaving out words a story cannot use. Fixed rather
     * than random, so the same session always offers the same words.
     */
    fun pick(
        order: List<String>,
        misses: Map<String, Int>,
        usable: (String) -> Boolean,
        limit: Int = StoryBuilderModel.MAX_ITEMS,
    ): List<String> {
        val session = order.distinct().filter(usable)
        val missed = session.filter { (misses[it] ?: 0) > 0 }
            // A stable sort: equal counts keep the session's order.
            .sortedByDescending { misses[it] ?: 0 }
        val rest = session.filter { (misses[it] ?: 0) == 0 }
        return (missed + rest).take(limit)
    }

    /**
     * The row's second line: the words, then the price, 「用 sidewalk · 3–10 點」.
     *
     * The price and the dot before it never break apart: wrapped, it read as
     * 「3–」 ending one line and 「10 點」 starting the next, or as a line
     * opening with 「·」. A long line wraps between the words instead.
     */
    fun detail(words: String, price: String): String = words + "\u00A0·\u00A0" + unbreakable(price)

    /** [text] kept on one line: a word joiner between every character and no-break spaces. */
    fun unbreakable(text: String): String =
        text.replace(' ', '\u00A0').codePoints().toArray().joinToString("\u2060") { String(Character.toChars(it)) }

    /**
     * Whether a story can be started now, judged by the offer kept for this
     * launch. One remembered from an earlier launch may be another account's
     * balance, so it does not count.
     */
    fun canStart(entry: AssistantOfferCache.Entry<StoryOffer>?): Boolean =
        entry != null && entry.current && entry.offer.available >= entry.offer.maxPoints

    /** The row for a finished session, or null when it should not be there. */
    suspend fun offer(
        order: List<String>,
        misses: Map<String, Int>,
        uiLanguage: String,
        cache: StoryOfferCache,
        fetch: suspend () -> StoryOffer,
        candidates: List<Word>,
    ): Offer? {
        cache.prefetch(uiLanguage, fetch)
        val entry = cache.entry(uiLanguage)?.takeIf(::canStart) ?: return null
        val usable = candidates.mapTo(HashSet()) { it.id }
        val ids = pick(order, misses, usable::contains)
        if (ids.isEmpty()) return null
        return Offer(ids, entry.offer.minPoints, entry.offer.maxPoints)
    }
}

/**
 * The row itself: Moira asking, then the picked words and the price range,
 * in a [NextStepRow].
 *
 * @param words the session's words, to print the picked ones as they were studied.
 */
@Composable
fun StorySuggestionRow(
    offer: StorySuggestion.Offer,
    words: List<StudyQueueWord>,
    uiLang: String,
    onOpen: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val byId = words.associateBy { it.id }
    // 頓號 between the words, a comma in an English interface.
    val separator = if (uiLang == "en") ", " else "、"
    val headwords = offer.wordIds.mapNotNull { byId[it]?.word }.joinToString(separator)
    NextStepRow(
        title = stringResource(R.string.story_suggestion_title),
        detail = StorySuggestion.detail(
            words = stringResource(R.string.story_suggestion_words, headwords),
            price = stringResource(R.string.story_suggestion_price, offer.minPoints, offer.maxPoints),
        ),
        onClick = { onOpen(offer.wordIds) },
        modifier = modifier.testTag("study.storySuggestion"),
    )
}

/**
 * The frame of a row that says where the page goes next: a question, a line
 * under it, an arrow, all on a tint of the current colour. 故事推薦 and
 * 走一遍 both use it.
 *
 * It is where the page goes next, so it sits on the tint. A plain row between
 * two rules read as part of the list above it and was passed over (2026-12-04).
 * Still no cat and no card.
 */
@Composable
fun NextStepRow(title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(TujiColor.Current.copy(alpha = 0.2f))
            .heightIn(min = 64.dp)
            .tujiClickable(onClick = onClick)
            .padding(horizontal = TujiSpace.S4, vertical = TujiSpace.S3),
        horizontalArrangement = Arrangement.spacedBy(TujiSpace.S3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = TujiType.h3, color = TujiColor.Ink)
            Text(
                detail,
                style = TujiType.bodySm,
                color = TujiColor.Ink2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.size(28.dp).background(TujiColor.Ink, CircleShape), contentAlignment = Alignment.Center) {
            TujiGlyph.ArrowRight(size = 14.dp, tint = TujiColor.Paper)
        }
    }
}
