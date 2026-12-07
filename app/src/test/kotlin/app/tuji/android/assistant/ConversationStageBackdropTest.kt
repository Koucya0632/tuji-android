package app.tuji.android.assistant

import androidx.compose.ui.geometry.Size
import app.tuji.android.core.design.MascotPose
import app.tuji.android.core.scenes.SceneCatalog
import app.tuji.android.scenes.StageBackdrop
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
            "bg-konbini-register" to 0.55f, "scene-bg-cafe" to 0.46f, "scene-bg-izakaya" to 0.47f,
            "scene-bg-conveyor-sushi" to 0.60f, "scene-bg-airport-check-in" to 0.43f, "scene-bg-car-rental" to 0.65f,
            "scene-bg-station-ticket-office" to 0.54f, "scene-bg-hotel-check-in" to 0.46f, "scene-bg-ryokan" to 0.58f,
            "scene-bg-drugstore-checkout" to 0.52f, "scene-bg-electronics-store" to 0.56f,
            "scene-bg-department-tax-refund" to 0.53f, "scene-bg-post-office" to 0.58f, "scene-bg-hair-salon" to 0.65f,
        )
        expected.forEach { (name, edge) -> assertEquals(name, edge, StageBackdrop.named(name).counterEdge!!, 0f) }
    }

    /** Whatever the photo, however it is fitted, the visible figure ends on the counter's back edge. */
    @Test fun `her visible bottom sits on the counter edge of every cropped backdrop`() {
        val stage = Size(390f, 360f)
        (releasedBackgrounds() - noCounter).forEach { name ->
            val counterY = ConversationStageLayout.counterY(stage, name)
            assertNotNull(name, counterY)
            val frame = ConversationStageLayout.spriteFrame(stage, counterY!!, behindCounter = true, pose = MascotPose.Wave)
            assertEquals(name, counterY, frame.bottom, 0.001f)
            assertTrue("$name edge on stage", counterY > 0f && counterY < stage.height)
        }
    }

    /** The edge is a fraction of the photo, so a photo scaled up and shifted moves it with it. */
    @Test fun `the counter edge follows how the photo is fitted into the stage`() {
        val stage = Size(390f, 360f)
        val y = ConversationStageLayout.counterY(stage, "scene-bg-cafe")!!
        // 390x360 stage, 2:3 photo: scaled to 390 wide, 585 tall, focus y 0.62 -> origin = max(360-585, 180-0.62*585)
        val drawn = 585f
        val origin = minOf(0f, maxOf(stage.height - drawn, stage.height / 2 - 0.62f * drawn))
        assertEquals(origin + 0.46f * drawn, y, 0.01f)
    }

    @Test fun `a backdrop with no edge is drawn uncropped even when asked to stand behind`() {
        val stage = Size(390f, 360f)
        assertNull(ConversationStageLayout.counterY(stage, "scene-bg-taxi"))
    }
}
