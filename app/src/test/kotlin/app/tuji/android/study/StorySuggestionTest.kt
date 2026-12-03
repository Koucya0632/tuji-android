package app.tuji.android.study

import app.tuji.android.assistant.AssistantOfferCache
import app.tuji.android.assistant.StoryOfferCache
import app.tuji.android.core.model.StoryOffer
import app.tuji.android.core.model.Word
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** 故事推薦 — which words a finished session offers to 情境故事, and whether the row is there at all. */
class StorySuggestionTest {

    private val everything: (String) -> Boolean = { true }

    private fun offer(available: Int) = StoryOffer(minPoints = 3, maxPoints = 10, available = available)

    // Which words

    @Test fun `missed words come first, most misses first`() {
        val picked = StorySuggestion.pick(listOf("a", "b", "c", "d", "e"), mapOf("d" to 1, "b" to 3, "e" to 2), everything)
        assertEquals(listOf("b", "e", "d"), picked)
    }

    @Test fun `equal misses keep the session order`() {
        val picked = StorySuggestion.pick(listOf("a", "b", "c", "d"), mapOf("d" to 1, "b" to 1), everything)
        assertEquals(listOf("b", "d", "a"), picked)
    }

    @Test fun `the rest fill in session order`() {
        assertEquals(listOf("a", "b", "c"), StorySuggestion.pick(listOf("a", "b", "c", "d"), emptyMap(), everything))
    }

    @Test fun `a short session uses every word`() {
        assertEquals(listOf("a", "b"), StorySuggestion.pick(listOf("a", "b"), emptyMap(), everything))
    }

    @Test fun `words a story cannot use are skipped and replaced`() {
        val picked = StorySuggestion.pick(listOf("a", "b", "c", "d", "e"), mapOf("b" to 2), usable = { it != "b" && it != "c" })
        assertEquals(listOf("a", "d", "e"), picked)
    }

    @Test fun `a word seen twice counts once`() {
        assertEquals(listOf("a", "b", "c"), StorySuggestion.pick(listOf("a", "a", "b", "b", "c"), emptyMap(), everything))
    }

    // Whether it shows

    @Test fun `only an offer read this launch that covers a story counts`() {
        assertTrue(StorySuggestion.canStart(AssistantOfferCache.Entry(offer(10), current = true)))
        assertFalse(StorySuggestion.canStart(AssistantOfferCache.Entry(offer(9), current = true)))
        assertFalse(StorySuggestion.canStart(AssistantOfferCache.Entry(offer(500), current = false)))
        assertFalse(StorySuggestion.canStart(null))
    }

    private val dictionary = listOf(Word("apple", "りんご"), Word("banana", "バナナ"), Word("pen", "ペン"), Word("cup", "コップ"))

    private suspend fun suggest(
        fetch: suspend () -> StoryOffer,
        order: List<String> = listOf("apple", "banana", "pen", "cup"),
        misses: Map<String, Int> = mapOf("pen" to 1),
    ) = StorySuggestion.offer(order, misses, "zh-Hant", StoryOfferCache(null), fetch, dictionary)

    @Test fun `an account that can start a story gets the row`() = runTest {
        assertEquals(
            StorySuggestion.Offer(listOf("pen", "apple", "banana"), minPoints = 3, maxPoints = 10),
            suggest({ offer(150) }),
        )
    }

    @Test fun `too few points hides the row`() = runTest {
        assertNull(suggest({ offer(9) }))
    }

    @Test fun `an account whose offer cannot be read is never sent anywhere`() = runTest {
        // Not a 罐頭點數 account, or signed out.
        assertNull(suggest({ throw IOException("offline") }))
    }

    @Test fun `words a story cannot take are left out, and none left means no row`() = runTest {
        assertEquals(listOf("cup"), suggest({ offer(150) }, order = listOf("gone", "cup"), misses = mapOf("gone" to 2))?.wordIds)
        assertNull(suggest({ offer(150) }, order = listOf("gone"), misses = emptyMap()))
    }

    @Test fun `the price reads the same but cannot break`() {
        for (price in listOf("3–10 點", "3〜10ポイント", "3–10 pts")) {
            val kept = StorySuggestion.unbreakable(price)
            assertFalse(kept.contains(' '))
            assertEquals(price, shown(kept))
            assertEquals(price.length * 2 - 1, kept.length)
        }
    }

    @Test fun `the line can only wrap between the words`() {
        val line = StorySuggestion.detail(words = "With street sign", price = "3–10 pts")
        assertEquals("With street sign · 3–10 pts", shown(line))
        // The only ordinary spaces left are the words' own.
        assertEquals(2, line.count { it == ' ' })
    }

    private fun shown(text: String) = text.replace("\u2060", "").replace('\u00A0', ' ')
}
