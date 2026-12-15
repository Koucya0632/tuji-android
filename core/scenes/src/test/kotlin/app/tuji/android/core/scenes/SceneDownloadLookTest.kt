package app.tuji.android.core.scenes

import app.tuji.android.core.scenes.SceneDownloadLook.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneDownloadLookTest {
    private val missing = SceneMedia(missing = listOf(SceneMediaFile("x.mp3", "a".repeat(64) + ".mp3", 1)))
    private val free = SceneFixture.scene(SceneFixture.sceneJson("cafe"))
    private val freeMissing = SceneFixture.scene(SceneFixture.sceneJson("bank")).copy(media = missing)
    private val lockedMissing = SceneFixture.scene(SceneFixture.sceneJson("visa", access = "lifetime")).copy(media = missing)

    @Test fun `each state has its call`() {
        assertEquals(Call.Practise, SceneDownloadLook.call(null))
        assertEquals(Call.Busy(0), SceneDownloadLook.call(SceneDownload.Waiting))
        assertEquals(Call.Busy(41), SceneDownloadLook.call(SceneDownload.Downloading(0.416f)))
        assertEquals(Call.Busy(99), SceneDownloadLook.call(SceneDownload.Downloading(0.999f)))
        assertEquals(Call.Busy(99), SceneDownloadLook.call(SceneDownload.Downloading(1f)))
        assertEquals(Call.Retry, SceneDownloadLook.call(SceneDownload.Failed))
        assertEquals(Call.Offline, SceneDownloadLook.call(SceneDownload.Offline))
    }

    @Test fun `a locked scene not downloaded does not matter to a free account`() {
        assertTrue(SceneDownloadLook.everythingIsHere(listOf(free, lockedMissing), isMember = false))
        assertFalse(SceneDownloadLook.everythingIsHere(listOf(free, lockedMissing), isMember = true))
        assertFalse(SceneDownloadLook.everythingIsHere(listOf(free, freeMissing), isMember = false))
    }

    @Test fun `offline the card offers only what is here`() {
        val scenes = listOf(freeMissing, free, lockedMissing)
        fun pick(online: Boolean, isMember: Boolean = false) =
            SceneCards.pick(scenes, SceneProgressBook(), LocalDay(java.time.LocalDate.of(2026, 12, 15))) { SceneCards.canOpen(it, isMember, online) }?.scene?.id?.raw
        assertEquals("cafe", pick(online = false))
        assertEquals("bank", pick(online = true))
        assertTrue(SceneCards.canOpen(lockedMissing, isMember = true, online = true))
        assertFalse(SceneCards.canOpen(lockedMissing, isMember = true, online = false))
        assertFalse(SceneCards.canOpen(lockedMissing, isMember = false, online = true))
    }
}
