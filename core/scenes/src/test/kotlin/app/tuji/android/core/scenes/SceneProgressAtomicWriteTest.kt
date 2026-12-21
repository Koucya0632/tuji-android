package app.tuji.android.core.scenes

import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class SceneProgressAtomicWriteTest {
    @Test fun `replacement failure preserves old book and cleans temporary file`() {
        val directory = Files.createTempDirectory("scene-atomic-write").toFile()
        val original = SceneProgressStore(directory).apply { use("account") }
        original.update { it.copy(finishedScenes = setOf(SceneId("original"))) }
        val file = directory.resolve("account.json")
        val originalBytes = file.readBytes()
        val errors = mutableListOf<String>()
        val failing = SceneProgressStore(directory, log = errors::add).apply {
            replaceFile = { _, _ -> throw IOException("test") }
            use("account")
        }
        failing.update { it.copy(finishedScenes = setOf(SceneId("candidate"))) }
        assertArrayEquals(originalBytes, file.readBytes())
        assertEquals(listOf("account.json", "account.json.lock"), directory.list()?.sorted())
        assertTrue(errors.any { it.contains("not saved") })
        val reopened = SceneProgressStore(directory).apply { use("account") }
        assertEquals(setOf(SceneId("original")), reopened.book.value.finishedScenes)
    }

    @Test fun `existing trailing log lambda still receives write errors`() {
        val parent = Files.createTempDirectory("scene-log-compat").toFile()
        val messages = mutableListOf<String>()
        val store = SceneProgressStore(parent, bundled = { SceneCatalog.empty }) { messages.add(it) }
        store.use("account")
        store.replaceFile = { _, _ -> throw IOException("test write failure") }
        store.update { it.copy(finishedScenes = setOf(SceneId("candidate"))) }
        assertTrue(messages.any { it.contains("not saved") })
    }

    @Test fun `successful replacement remains readable after reopening`() {
        val directory = Files.createTempDirectory("scene-atomic-success").toFile()
        val store = SceneProgressStore(directory).apply { use("account") }
        store.update { it.copy(finishedScenes = setOf(SceneId("first"))) }
        store.update { it.copy(finishedScenes = setOf(SceneId("second"))) }
        val reopened = SceneProgressStore(directory).apply { use("account") }
        assertEquals(setOf(SceneId("second")), reopened.book.value.finishedScenes)
        assertEquals(listOf("account.json", "account.json.lock"), directory.list()?.sorted())
    }
}
