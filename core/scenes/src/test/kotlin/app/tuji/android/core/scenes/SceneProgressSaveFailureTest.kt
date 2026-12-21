package app.tuji.android.core.scenes

import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.junit.Assert.*
import org.junit.Test

class SceneProgressSaveFailureTest {
    @Test fun `failed writes are visible and retry saves the latest in-memory progress`() {
        val dir = Files.createTempDirectory("scene-save-retry").toFile()
        val store = SceneProgressStore(dir).apply { use("a") }
        store.replaceFile = { _, _ -> throw IOException("fail") }
        store.update { it.copy(finishedScenes = setOf(SceneId("one"))) }
        assertEquals(SceneProgressStore.SaveStatus.Unsaved, store.saveStatus.value)
        store.update { it.copy(finishedScenes = it.finishedScenes + SceneId("two")) }
        assertEquals(setOf(SceneId("one"), SceneId("two")), store.book.value.finishedScenes)
        assertFalse(dir.resolve("a.json").exists())
        store.replaceFile = { source, target -> Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        assertTrue(store.retrySave("a", store.currentEpoch()))
        assertEquals(SceneProgressStore.SaveStatus.Saved, store.saveStatus.value)
        assertEquals(setOf(SceneId("one"), SceneId("two")), SceneProgressStore(dir).apply { use("a") }.book.value.finishedScenes)
    }

    @Test fun `retry after conflict reports save failure once preimage is restored`() {
        val dir = Files.createTempDirectory("scene-save-conflict-restored").toFile()
        val store = SceneProgressStore(dir).apply { use("a") }
        store.update { it.copy(finishedScenes = setOf(SceneId("saved"))) }
        val file = dir.resolve("a.json")
        val old = file.readBytes()
        store.replaceFile = { _, _ -> throw IOException("failure") }
        store.update { it.copy(finishedScenes = it.finishedScenes + SceneId("pending")) }
        file.writeText("external")
        assertFalse(store.retrySave("a", store.currentEpoch()))
        assertEquals(SceneProgressStore.SaveStatus.Conflict, store.saveStatus.value)
        file.writeBytes(old)
        assertFalse(store.retrySave("a", store.currentEpoch()))
        assertEquals(SceneProgressStore.SaveStatus.Unsaved, store.saveStatus.value)
        assertArrayEquals(old, file.readBytes())
    }

    @Test fun `failed migration remains unsaved and can retry against original bytes`() {
        val dir = Files.createTempDirectory("scene-save-migration").toFile()
        val file = dir.resolve("a.json").apply { writeText(" { } ") }
        val store = SceneProgressStore(dir)
        store.replaceFile = { _, _ -> throw IOException("fail migration") }
        store.use("a")
        assertTrue(store.readable.value)
        assertEquals(SceneProgressStore.SaveStatus.Unsaved, store.saveStatus.value)
        assertEquals(" { } ", file.readText())
        store.replaceFile = { source, target -> Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
        assertTrue(store.retrySave("a", store.currentEpoch()))
        assertEquals(SceneProgressStore.SaveStatus.Saved, store.saveStatus.value)
    }

    @Test fun `retry refuses external change and stale account without touching disk`() {
        val dir = Files.createTempDirectory("scene-save-conflict").toFile()
        val store = SceneProgressStore(dir).apply { use("a") }
        store.update { it.copy(finishedScenes = setOf(SceneId("saved"))) }
        val epoch = store.currentEpoch()
        store.replaceFile = { _, _ -> throw IOException("fail") }
        store.update { it.copy(finishedScenes = it.finishedScenes + SceneId("pending")) }
        val external = dir.resolve("a.json").apply { writeText("external change") }
        assertFalse(store.retrySave("a", epoch))
        assertEquals(SceneProgressStore.SaveStatus.Conflict, store.saveStatus.value)
        assertEquals("external change", external.readText())
        store.use("b"); store.use("a")
        assertFalse(store.retrySave("a", epoch))
        assertEquals("external change", external.readText())
    }
}
