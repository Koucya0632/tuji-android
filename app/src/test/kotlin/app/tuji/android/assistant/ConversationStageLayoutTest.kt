package app.tuji.android.assistant

import androidx.compose.ui.geometry.Size
import app.tuji.android.core.design.MascotPose
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationStageLayoutTest {
    private val stage = Size(390f, 360f)

    @Test fun `when the counter is within reach her visible height runs from the head line to it`() {
        val counterY = 150f
        MascotPose.entries.forEach { pose ->
            val frame = ConversationStageLayout.spriteFrame(stage, counterY, behindCounter = true, pose = pose)
            assertEquals(pose.name, stage.height * 0.04f, frame.top, 0.001f)
            assertEquals(pose.name, counterY, frame.bottom, 0.001f)
        }
    }

    /** She is held to 0.6 of the width, so on a tall stage she cannot grow to the counter: she moves down to it instead of floating. */
    @Test fun `on a tall stage her visible figure still ends on the counter with no gap`() {
        val tall = Size(390f, 500f)
        for (counterY in listOf(200f, 300f, 400f)) MascotPose.entries.forEach { pose ->
            val frame = ConversationStageLayout.spriteFrame(tall, counterY, behindCounter = true, pose = pose)
            val canvas = ConversationStageLayout.canvas(pose, frame)
            assertEquals("$pose $counterY", counterY, frame.bottom, 0.001f)
            assertTrue("$pose $counterY width", frame.width <= tall.width * 0.6f + 0.001f)
            // The drawn figure's feet are at or below the edge, so the crop hides them: nothing floats.
            val feet = canvas.top + ConversationStageLayout.bounds(pose).bottom * canvas.height
            assertTrue("$pose $counterY feet $feet above edge", feet >= counterY - 0.001f)
            // And the figure shown is not stretched short of the frame: visible share of her height fills it.
            assertEquals("$pose $counterY", frame.height, ConversationStageLayout.VISIBLE_SHARE * ConversationStageLayout.FIGURE_ASPECT * frame.width, 0.001f)
        }
    }

    @Test fun `the crop hides everything below the counter and only that`() {
        listOf(Size(390f, 360f), Size(390f, 500f), Size(360f, 330f)).forEach { st ->
            (CROPPED).forEach { name ->
                val counterY = ConversationStageLayout.counterY(st, name)!!
                MascotPose.entries.forEach { pose ->
                    val frame = ConversationStageLayout.spriteFrame(st, counterY, true, pose)
                    val canvas = ConversationStageLayout.canvas(pose, frame)
                    val crop = ConversationStageLayout.cropHeight(canvas, counterY, true)
                    assertEquals("$name $pose", counterY, canvas.top + crop, 0.01f)
                    val feet = canvas.top + ConversationStageLayout.bounds(pose).bottom * canvas.height
                    assertTrue("$name $pose feet end above the counter edge", feet >= counterY - 0.01f)
                }
            }
        }
    }

    @Test fun `without a counter nothing is cropped`() {
        val frame = ConversationStageLayout.spriteFrame(stage, 250f, false, MascotPose.Wave)
        val canvas = ConversationStageLayout.canvas(MascotPose.Wave, frame)
        assertEquals(canvas.height, ConversationStageLayout.cropHeight(canvas, null, true), 0f)
        assertEquals(canvas.height, ConversationStageLayout.cropHeight(canvas, 250f, false), 0f)
    }

    @Test fun `the sprite is never wider than sixty percent of the stage`() {
        for (behind in listOf(true, false)) for (counterY in listOf(120f, 250f, 340f)) MascotPose.entries.forEach { pose ->
            val frame = ConversationStageLayout.spriteFrame(stage, counterY, behind, pose)
            assertTrue("$pose $behind $counterY", frame.width <= stage.width * 0.6f + 0.001f)
        }
    }

    @Test fun `standing in front keeps her feet and sides inside the stage`() {
        val frame = ConversationStageLayout.spriteFrame(stage, 250f, behindCounter = false, pose = MascotPose.Wave)
        assertTrue(frame.bottom <= stage.height)
        assertTrue(frame.left >= 0f && frame.right <= stage.width)
    }

    /** The table is checked against the artwork itself, so a wrong number cannot hide behind its own arithmetic. */
    @Test fun `the pose bounds match the drawn pixels of every mascot image`() {
        MascotPose.entries.forEach { pose ->
            val file = File("../core/design/src/main/res/drawable-nodpi/mascot_${pose.name.lowercase()}.png")
            val img = ImageIO.read(file)
            var l = img.width; var t = img.height; var r = 0; var b = 0
            for (y in 0 until img.height) for (x in 0 until img.width) {
                if ((img.getRGB(x, y) ushr 24) > 40) { l = minOf(l, x); t = minOf(t, y); r = maxOf(r, x + 1); b = maxOf(b, y + 1) }
            }
            val bounds = ConversationStageLayout.bounds(pose)
            assertEquals("${pose.name} left", l.toFloat() / img.width, bounds.left, 0.003f)
            assertEquals("${pose.name} top", t.toFloat() / img.height, bounds.top, 0.003f)
            assertEquals("${pose.name} right", r.toFloat() / img.width, bounds.right, 0.003f)
            assertEquals("${pose.name} bottom", b.toFloat() / img.height, bounds.bottom, 0.003f)
        }
    }

    /** The head tops land on one line because the table says where each drawing's head starts. */
    @Test fun `the standing poses draw their head top at the same line`() {
        val frame = ConversationStageLayout.spriteFrame(stage, 250f, behindCounter = true, pose = MascotPose.Wave)
        val tops = listOf(MascotPose.Wave, MascotPose.Think, MascotPose.Cheer).map {
            val canvas = ConversationStageLayout.canvas(it, frame)
            canvas.top + ConversationStageLayout.bounds(it).top * canvas.height
        }
        tops.forEach { assertEquals(frame.top, it, 0.5f) }
    }

    @Test fun `a long line is capped at its share of the stage`() {
        assertEquals(0.36f, ConversationStageLayout.DIALOGUE_SHARE, 0f)
        assertTrue(ConversationStageLayout.dialogueMaxHeight(360f) <= 360f * 0.36f + 0.001f)
    }

    private companion object {
        val CROPPED = listOf(
            "bg-konbini-register", "scene-bg-cafe", "scene-bg-izakaya", "scene-bg-conveyor-sushi", "scene-bg-airport-check-in",
            "scene-bg-car-rental", "scene-bg-station-ticket-office", "scene-bg-hotel-check-in", "scene-bg-ryokan",
            "scene-bg-drugstore-checkout", "scene-bg-electronics-store", "scene-bg-department-tax-refund",
            "scene-bg-post-office", "scene-bg-hair-salon",
        )
    }
}
