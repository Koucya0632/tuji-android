package app.tuji.android.scenes

import androidx.test.platform.app.InstrumentationRegistry
import app.tuji.android.core.scenes.SceneId
import app.tuji.android.core.scenes.SceneProgressStore
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class SceneProgressConcurrentStoreAndroidTest {
    @Test fun androidFileLockProtectsAgainstStaleStoreAndContention() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "scene-concurrency-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val first = SceneProgressStore(dir).apply { use("a") }
            val stale = SceneProgressStore(dir).apply { use("a") }
            FileChannel.open(dir.resolve("a.json.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
                channel.lock().use {
                    first.update { it.copy(finishedScenes = setOf(SceneId("first"))) }
                    assertEquals(SceneProgressStore.SaveStatus.Unsaved, first.saveStatus.value)
                    assertFalse(dir.resolve("a.json").exists())
                }
            }
            assertTrue(first.retrySave("a", first.ownerVersion.value))
            val saved = dir.resolve("a.json").readBytes()
            stale.update { it.copy(finishedScenes = setOf(SceneId("second"))) }
            assertEquals(SceneProgressStore.SaveStatus.Conflict, stale.saveStatus.value)
            assertArrayEquals(saved, dir.resolve("a.json").readBytes())
        } finally { dir.deleteRecursively() }
    }
}
