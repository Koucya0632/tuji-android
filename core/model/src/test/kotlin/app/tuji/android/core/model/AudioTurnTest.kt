package app.tuji.android.core.model

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AudioTurnTest {
    @Test fun `new sound prevents delayed failure fallback and old close from taking turn`() {
        val turns = AudioTurn()
        val events = mutableListOf<String>()
        val a = turns.claim()
        val queuedFallback = { turns.ifCurrent(a) { events += "old fallback" } }
        val b = turns.claim()
        turns.invalidate(a)
        queuedFallback()
        turns.ifCurrent(b) { events += "new audio" }
        assertEquals(listOf("new audio"), events)
        val replay = turns.claim()
        turns.ifCurrent(replay) { events += "replay" }
        assertEquals(listOf("new audio", "replay"), events)
    }

    @Test fun `fallback submission and a new claim serialize without deadlock`() {
        val turns = AudioTurn()
        val old = turns.claim()
        val entered = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val finished = CountDownLatch(2)
        val first = thread {
            turns.ifCurrent(old) { entered.countDown(); proceed.await(2, TimeUnit.SECONDS) }
            finished.countDown()
        }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        val second = thread { turns.claim(); finished.countDown() }
        proceed.countDown()
        assertEquals(true, finished.await(2, TimeUnit.SECONDS))
        first.join(); second.join()
        assertFalse(turns.ifCurrent(old) { true } ?: false)
    }

    @Test fun `three fake engines stop displaced playback and stale dispose preserves new sound`() {
        val turns = AudioTurn()
        val active = mutableSetOf<String>()
        fun start(name: String): AudioTurn.Ticket {
            val ticket = turns.claim()
            active += name
            assertTrue(turns.attach(ticket) { active -= name })
            return ticket
        }
        val scene = start("scene")
        assertEquals(setOf("scene"), active)
        val recording = start("recording")
        assertEquals(setOf("recording"), active)
        val speech = start("speech")
        assertEquals(setOf("speech"), active)
        turns.invalidate(scene)
        turns.invalidate(recording)
        assertEquals(setOf("speech"), active)
        assertTrue(turns.isCurrent(speech))
    }

    @Test fun `same owner delayed turn invalidation keeps replay`() {
        val turns = AudioTurn()
        val a = turns.claim()
        val queuedStop = { turns.invalidate(a) }
        val b = turns.claim()
        queuedStop()
        assertTrue(turns.isCurrent(b))
    }
}
