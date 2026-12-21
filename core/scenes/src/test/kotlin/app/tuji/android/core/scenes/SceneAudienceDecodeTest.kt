package app.tuji.android.core.scenes

import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SceneAudienceDecodeTest {
    @Test fun `the scene decoder accepts an empty audience list but rejects null`() {
        val base = SceneFixture.sceneJson("audience", schema = 4)
        val original = "\"audience\":{\"primary\":\"travel\"}"
        fun withAudience(value: String) = base.replace(original, "\"audience\":$value")
        val absent = SceneFixture.scene(base)
        val empty = SceneFixture.scene(withAudience("""{"primary":"travel","also":[]}"""))
        assertEquals(emptyList<SceneAudience>(), absent.audience.also)
        assertEquals(absent.audience, empty.audience)
        assertThrows(SerializationException::class.java) {
            SceneFixture.scene(withAudience("""{"primary":"travel","also":null}"""))
        }
    }
}
