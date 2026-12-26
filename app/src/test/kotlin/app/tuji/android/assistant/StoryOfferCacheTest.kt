package app.tuji.android.assistant

import app.tuji.android.core.model.StoryOffer
import app.tuji.android.reminders.MemoryPrefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The offer carries a 罐頭點數 balance, so it is one account's. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StoryOfferCacheTest {

    private val prefs = MemoryPrefs()

    private fun offer(available: Int) =
        StoryOffer(minPoints = 2, maxPoints = 8, available = available, scenes = emptyList(), levels = emptyList())

    @Test fun `the next account does not get the last one's balance`() {
        val cache = StoryOfferCache(prefs)
        cache.store(offer(50), "ja")
        cache.store(offer(50), "zh-Hant")
        prefs.edit().putString("tuji.vocabulary.offer.v1", "kept by its owner").apply()

        cache.reset()

        assertNull(cache.entry("zh-Hant"))
        // Nor after a relaunch, in any language.
        val relaunched = StoryOfferCache(prefs)
        assertNull(relaunched.entry("zh-Hant"))
        assertNull(relaunched.entry("ja"))
        assertEquals(setOf("tuji.vocabulary.offer.v1"), prefs.all.keys)
    }

    @Test fun `an answer still on its way is not the next account's`() = runTest {
        val cache = StoryOfferCache(prefs)
        val late = CompletableDeferred<StoryOffer>()
        val first = async { cache.load("zh-Hant") { late.await() } }
        runCurrent()

        cache.reset()
        val next = async { cache.load("zh-Hant") { offer(3) } }
        runCurrent()
        late.complete(offer(50))

        assertEquals(50, first.await().available)
        assertEquals(3, next.await().available)
        assertEquals(3, cache.entry("zh-Hant")?.offer?.available)
    }
}
