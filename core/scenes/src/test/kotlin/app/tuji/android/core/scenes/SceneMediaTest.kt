package app.tuji.android.core.scenes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneMediaTest {
    @Test fun `decoding a scene leaves its media bundled`() {
        val scene = SceneFixture.scene(SceneFixture.sceneJson("cafe"))
        assertEquals(SceneMedia.Bundled, scene.media)
        assertTrue(scene.media.isReady)
    }

    @Test fun `a new photo uses the places it came with, a bundled one the table`() {
        val places = SceneCatalog.json.decodeFromString(
            StageBackdrop.serializer(),
            """{"focus":[0.4,0.6],"spots":[[0.5,0.7],[0.2,0.8]],"propWidth":0.2,"counterEdge":0.5}""",
        )
        assertEquals(StageBackdrop(0.4f, 0.6f, listOf(0.5f to 0.7f, 0.2f to 0.8f), 0.2f, 0.5f to 0.72f, 0.5f), places)
        val media = SceneMedia(backdrops = mapOf("new-photo" to places))
        assertEquals(places, media.backdrop("new-photo"))
        assertEquals(StageBackdrop.named("scene-bg-cafe"), media.backdrop("scene-bg-cafe"))
        assertEquals(0.46f, media.backdrop("scene-bg-cafe").counterEdge)
        assertNull(media.backdrop("no-such-photo").counterEdge)
    }

    @Test fun `a photo with nowhere to put a prop is refused`() {
        val refused = runCatching {
            SceneCatalog.json.decodeFromString(StageBackdrop.serializer(), """{"focus":[0.4,0.6],"spots":[],"propWidth":0.2}""")
        }
        assertTrue(refused.isFailure)
    }
}
