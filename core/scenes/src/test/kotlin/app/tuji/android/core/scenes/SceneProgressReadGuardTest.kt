package app.tuji.android.core.scenes

import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test

class SceneProgressReadGuardTest {
    @Test fun `unreadable account file is never replaced and only that owner may retry`() {
        val dir = Files.createTempDirectory("scene-read-failure").toFile()
        val file = dir.resolve("a.json")
        val invalid = byteArrayOf(0x7b, 0x22, 0x80.toByte(), 0x22, 0x7d)
        file.writeBytes(invalid)
        val store = SceneProgressStore(dir)
        store.use("a")
        val epoch = store.currentEpoch()
        assertFalse(store.readable.value)
        var called = false
        store.update { called = true; it }
        assertFalse(called)
        assertNull(store.withEpoch(epoch) { "accepted" })
        assertArrayEquals(invalid, file.readBytes())
        assertFalse(store.retryRead("b", epoch))
        assertArrayEquals(invalid, file.readBytes())
        // A valid replacement is loaded on retry, not silently overwritten.
        file.writeText("{}")
        assertTrue(store.retryRead("a", store.currentEpoch()))
        assertTrue(store.readable.value)
        assertEquals("current", store.withEpoch(epoch) { "current" })
        assertFalse(store.retryRead("a", store.currentEpoch()))
        store.update { it }
        assertTrue(file.readText().startsWith("{"))
    }

    @Test fun `reentrant owner change during retry cannot make an unreadable account writable`() {
        val dir = Files.createTempDirectory("scene-read-reentrant").toFile()
        val templateDir = Files.createTempDirectory("scene-read-template").toFile()
        val template = SceneProgressStore(templateDir).apply { use("a") }
        template.update { it.copy(finishedScenes = setOf(SceneId("finished"))) }
        val a = dir.resolve("a.json").apply { writeText("{bad a") }
        val b = dir.resolve("b.json").apply { writeText("{bad b") }
        val store = SceneProgressStore(dir).apply { use("a") }
        val epoch = store.currentEpoch()
        a.writeBytes(templateDir.resolve("a.json").readBytes())
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val job = scope.launch {
            store.book.collect { if (it.finishedScenes.isNotEmpty() && store.accountId == "a") store.use("b") }
        }
        store.retryRead("a", epoch)
        assertEquals("b", store.accountId)
        assertFalse(store.readable.value)
        store.update { it }
        assertEquals("{bad b", b.readText())
        job.cancel()
        scope.cancel()
    }

    @Test fun `reentrant newer owner change cannot be overwritten by an older switch`() {
        val dir = Files.createTempDirectory("scene-read-switch").toFile()
        dir.resolve("c.json").writeText("{bad c")
        val store = SceneProgressStore(dir).apply { use("a") }
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val job = scope.launch {
            store.readable.collect { if (!it && store.accountId == "a") store.use("c") }
        }
        store.use("b")
        assertEquals("c", store.accountId)
        assertFalse(store.readable.value)
        store.update { error("must not run") }
        assertEquals("{bad c", dir.resolve("c.json").readText())
        job.cancel()
        scope.cancel()
    }

    @Test fun `reentrant sign in during reset retains the newer owner`() {
        val dir = Files.createTempDirectory("scene-read-reset").toFile()
        dir.resolve("b.json").writeText("{bad b")
        val store = SceneProgressStore(dir).apply { use("a") }
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val job = scope.launch {
            store.readable.collect { if (!it && store.accountId == "a") store.use("b") }
        }
        store.reset()
        assertEquals("b", store.accountId)
        assertFalse(store.readable.value)
        assertNull(store.leaseForOwner("b").ifValid { "unsafe" })
        assertEquals("{bad b", dir.resolve("b.json").readText())
        job.cancel()
        scope.cancel()
    }

    @Test fun `malformed and unreadable files stay untouched through account changes`() {
        val dir = Files.createTempDirectory("scene-read-owners").toFile()
        val a = dir.resolve("a.json").apply { writeText("{broken") }
        val b = dir.resolve("b.json").apply { mkdir() }
        val store = SceneProgressStore(dir)
        store.use("a")
        val oldEpoch = store.currentEpoch()
        assertFalse(store.readable.value)
        store.use("b")
        assertFalse(store.readable.value)
        store.update { error("must not run") }
        assertTrue(b.isDirectory)
        store.use("a")
        assertFalse(store.readable.value)
        assertFalse(store.retryRead("a", oldEpoch))
        assertEquals("{broken", a.readText())
        store.use("new")
        assertTrue(store.readable.value)
        store.update { it }
        assertTrue(dir.resolve("new.json").isFile)
        assertEquals("{broken", a.readText())
        store.reset()
        assertTrue(store.readable.value)
    }
}
