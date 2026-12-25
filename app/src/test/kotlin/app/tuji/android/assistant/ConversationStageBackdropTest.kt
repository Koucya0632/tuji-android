package app.tuji.android.assistant

import androidx.compose.ui.geometry.Size
import app.tuji.android.core.design.MascotPose
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.core.scenes.StageBackdrop
import app.tuji.android.scenes.StagePhoto
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationStageBackdropTest {
    /** Photos with no counter to stand behind (a kiosk, a table, a fitting room). */
    private val noCounter = setOf(
        "scene-bg-fast-food", "scene-bg-ramen-shop", "scene-bg-taxi", "scene-bg-clothing-store",
        "story-restaurant-entrance", "story-restaurant-checkout", "story-restaurant-dining",
    )

    private val dir = File("src/main/assets/scenes")

    private fun releasedBackgrounds(): Set<String> {
        val read: (String) -> String = { File(dir, it).readText() }
        val index = SceneCatalog.index(read)
        return index.released.flatMap { id ->
            SceneCatalog.decode(id, read).stage?.steps?.values.orEmpty().map { it.background }
        }.toSet()
    }

    @Test fun `every released backdrop has a counter edge or is known to have none`() {
        val names = releasedBackgrounds()
        assertTrue("found ${names.size}", names.size > 15)
        names.forEach { name ->
            val edge = StageBackdrop.named(name).counterEdge
            if (name in noCounter) {
                assertNull("$name should not crop", edge)
            } else {
                assertNotNull("$name needs an explicit counterEdge", edge)
                assertTrue("$name edge $edge out of range", edge!! in 0.35f..0.8f)
            }
        }
    }

    @Test fun `an unknown backdrop is not cropped`() {
        assertNull(StageBackdrop.named("no-such-photo").counterEdge)
        assertNull(ConversationStageLayout.counterY(Size(390f, 360f), "no-such-photo"))
    }

    @Test fun `the measured edges are the ones iOS settled on`() {
        val expected = mapOf(
            "bg-konbini-register" to 0.558f, "scene-bg-cafe" to 0.46f, "scene-bg-izakaya" to 0.47f,
            "scene-bg-conveyor-sushi" to 0.60f, "scene-bg-airport-check-in" to 0.465f, "scene-bg-car-rental" to 0.65f,
            "scene-bg-station-ticket-office" to 0.54f, "scene-bg-hotel-check-in" to 0.485f, "scene-bg-ryokan" to 0.58f,
            "scene-bg-drugstore-checkout" to 0.52f, "scene-bg-electronics-store" to 0.56f,
            "scene-bg-department-tax-refund" to 0.53f, "scene-bg-post-office" to 0.557f, "scene-bg-hair-salon" to 0.595f,
        )
        expected.forEach { (name, edge) -> assertEquals(name, edge, StageBackdrop.named(name).counterEdge!!, 0f) }
    }

    /** Whatever the photo, however it is fitted, the visible figure ends on the counter's back edge. */
    @Test fun `her visible bottom sits on the counter edge of every cropped backdrop`() {
        val stage = Size(390f, 500f)
        (releasedBackgrounds() - noCounter).forEach { name ->
            val counterY = ConversationStageLayout.counterY(stage, name)
            assertNotNull(name, counterY)
            val frame = ConversationStageLayout.spriteFrame(stage, counterY!!, behindCounter = true, pose = MascotPose.Wave)
            assertEquals(name, counterY, frame.bottom, 0.001f)
            assertTrue("$name edge on stage", counterY > 0f && counterY < stage.height)
        }
    }

    /** Fixed values worked out by hand: 390x360 stage, 2:3 photo scaled to 390x585, then shifted toward its focus. */
    @Test fun `the counter edge lands where the fitted photo puts it`() {
        val stage = Size(390f, 360f)
        // cafe: focus y 0.62 -> origin -182.7, edge 0.46 -> -182.7 + 269.1
        assertEquals(86.4f, ConversationStageLayout.counterY(stage, "scene-bg-cafe")!!, 0.01f)
        // konbini: focus y 0.66 -> origin -206.1, edge 0.558 -> -206.1 + 326.43
        assertEquals(120.33f, ConversationStageLayout.counterY(stage, "bg-konbini-register")!!, 0.01f)
    }

    /** 場面練習 lowers the counter so the clerk's whole head shows under the strip, on a short stage too. */
    @Test fun `the practice clerk stands on the counter, clear of the strip`() {
        (releasedBackgrounds() - noCounter).forEach { name ->
            listOf(Size(393f, 420f), Size(393f, 300f), Size(375f, 215f)).forEach { stage ->
                val backdrop = StageBackdrop.named(name)
                val photo = StagePhoto(stage, backdrop, StagePhoto.Standing(top = 48f, lowest = backdrop.lowest(1, card = false), shortest = 60f))
                val figure = photo.figure
                assertNotNull("$name $stage", figure)
                assertEquals(name, photo.y(backdrop.counterEdge!!), figure!!.bottom, 0.5f)
                assertTrue("$name $stage", figure.top >= 47.5f)
                assertTrue("$name $stage fills", photo.originY <= 0f && photo.originY + photo.drawnH >= stage.height - 0.5f)
            }
        }
    }

    /** Scaling the whole stage scales the edge with it: the edge is a place in the photo, not a pixel row. */
    @Test fun `the edge stays at the same place in the photo when the stage is scaled`() {
        val small = ConversationStageLayout.counterY(Size(195f, 180f), "scene-bg-post-office")!!
        val big = ConversationStageLayout.counterY(Size(390f, 360f), "scene-bg-post-office")!!
        assertEquals(big, small * 2f, 0.01f)
    }

    @Test fun `a backdrop with no edge is drawn uncropped even when asked to stand behind`() {
        val stage = Size(390f, 360f)
        assertNull(ConversationStageLayout.counterY(stage, "scene-bg-taxi"))
    }
}
