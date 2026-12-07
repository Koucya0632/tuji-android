package app.tuji.android.assistant

import androidx.compose.ui.geometry.Size
import app.tuji.android.core.design.MascotPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationStageLayoutTest {
    private val stage = Size(390f, 360f)

    @Test fun `behind the counter the visible height ends at the counter`() {
        val counterY = 250f
        MascotPose.entries.forEach { pose ->
            val frame = ConversationStageLayout.spriteFrame(stage, counterY, behindCounter = true, pose = pose)
            assertEquals(pose.name, counterY - frame.top, frame.height, 0.001f)
            assertTrue(pose.name, frame.bottom <= counterY + 0.001f)
        }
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

    @Test fun `every pose puts its head top on the same line`() {
        val frame = ConversationStageLayout.spriteFrame(stage, 250f, behindCounter = true, pose = MascotPose.Wave)
        MascotPose.entries.forEach { pose ->
            val canvas = ConversationStageLayout.canvas(pose, frame)
            val headTop = canvas.top + ConversationStageLayout.bounds(pose).top * canvas.height
            assertEquals(pose.name, frame.top, headTop, 0.001f)
        }
    }

    @Test fun `a long line is capped at its share of the stage`() {
        assertEquals(0.36f, ConversationStageLayout.DIALOGUE_SHARE, 0f)
        assertTrue(ConversationStageLayout.dialogueMaxHeight(360f) <= 360f * 0.36f + 0.001f)
    }
}
