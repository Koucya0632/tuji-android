package app.tuji.android.core.scenes

import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test

class SceneProgressWriteReentrancyTest {
    @Test fun `write error callback switching accounts cannot put old progress in new owner`() {
        val dir = Files.createTempDirectory("scene-write-switch").toFile()
        lateinit var store: SceneProgressStore
        store = SceneProgressStore(dir, log = { if (it.contains("not saved")) store.use("b") })
        store.use("a")
        store.replaceFile = { _, _ -> throw java.io.IOException("simulated") }
        store.update { it.copy(finishedScenes = setOf(SceneId("from-a"))) }
        assertEquals("b", store.accountId)
        assertEquals(emptySet<SceneId>(), store.book.value.finishedScenes)
        assertEquals(emptySet<SceneId>(), SceneProgressStore(dir).apply { use("b") }.book.value.finishedScenes)
    }

    @Test fun `write failure callback returning to same account cannot revive old proposal`() {
        val dir = Files.createTempDirectory("scene-write-aba").toFile()
        SceneProgressStore(dir).apply {
            use("a")
            update { it.copy(finishedScenes = setOf(SceneId("saved"))) }
        }
        lateinit var store: SceneProgressStore
        var switched = false
        store = SceneProgressStore(dir, log = {
            if (it.contains("not saved") && !switched) {
                switched = true
                store.use("b")
                store.use("a")
            }
        })
        store.use("a")
        store.replaceFile = { _, _ -> throw java.io.IOException("simulated") }
        store.update { it.copy(finishedScenes = it.finishedScenes + SceneId("stale")) }
        assertEquals("a", store.accountId)
        assertEquals(setOf(SceneId("saved")), store.book.value.finishedScenes)
        assertEquals(setOf(SceneId("saved")), SceneProgressStore(dir).apply { use("a") }.book.value.finishedScenes)
    }

    @Test fun `observer updating progress during notification cannot make disk older than memory`() {
        val dir = Files.createTempDirectory("scene-write-observer").toFile()
        val store = SceneProgressStore(dir).apply { use("a") }
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val job = scope.launch {
            store.book.collect { book ->
                if (book.finishedScenes == setOf(SceneId("first"))) {
                    store.update { it.copy(finishedScenes = it.finishedScenes + SceneId("second")) }
                }
            }
        }
        store.update { it.copy(finishedScenes = setOf(SceneId("first"))) }
        val expected = setOf(SceneId("first"), SceneId("second"))
        assertEquals(expected, store.book.value.finishedScenes)
        assertEquals(expected, SceneProgressStore(dir).apply { use("a") }.book.value.finishedScenes)
        job.cancel(); scope.cancel()
    }
}
