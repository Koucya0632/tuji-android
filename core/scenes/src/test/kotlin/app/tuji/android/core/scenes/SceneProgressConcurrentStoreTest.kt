package app.tuji.android.core.scenes

import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.CompletableFuture
import java.nio.file.StandardCopyOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class SceneProgressConcurrentStoreTest {
    @Test fun `migration cannot replace a file changed after its read`() {
        val dir = Files.createTempDirectory("scene-migration-race").toFile()
        val file = dir.resolve("a.json").apply { writeText(" { } ") }
        var changed = false
        val store = SceneProgressStore(dir, bundled = {
            if (!changed) { changed = true; file.writeText("{}") }
            SceneCatalog.empty
        })
        store.use("a")
        assertTrue(store.readable.value)
        assertEquals(SceneProgressStore.SaveStatus.Conflict, store.saveStatus.value)
        assertEquals("{}", file.readText())
    }

    @Test fun `another process holding the account lock prevents writing without blocking`() {
        val dir = Files.createTempDirectory("scene-process-lock").toFile()
        val store = SceneProgressStore(dir).apply { use("a") }
        val classPath = listOf(
            SceneProgressLockProcess::class.java.protectionDomain.codeSource.location.toURI().path,
            kotlin.Unit::class.java.protectionDomain.codeSource.location.toURI().path,
        ).joinToString(File.pathSeparator)
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val process = ProcessBuilder(java, "-cp", classPath, SceneProgressLockProcess::class.java.name,
            dir.resolve("a.json.lock").absolutePath).redirectErrorStream(true).start()
        try {
            val ready = CompletableFuture.supplyAsync { process.inputStream.bufferedReader().readLine() }
            assertEquals("locked", ready.get(10, TimeUnit.SECONDS))
            store.update { it.copy(finishedScenes = setOf(SceneId("pending"))) }
            assertEquals(SceneProgressStore.SaveStatus.Unsaved, store.saveStatus.value)
            assertFalse(dir.resolve("a.json").exists())
            process.outputStream.write("release\n".toByteArray())
            process.outputStream.flush()
            assertTrue(process.waitFor(10, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue())
            assertTrue(store.retrySave("a", store.currentEpoch()))
            assertEquals(setOf(SceneId("pending")), SceneProgressStore(dir).apply { use("a") }.book.value.finishedScenes)
        } finally {
            process.destroyForcibly()
        }
    }

    @Test fun `concurrent writers fail fast and then detect the newer file`() {
        val dir = Files.createTempDirectory("scene-two-writers").toFile()
        val first = SceneProgressStore(dir).apply { use("a") }
        val second = SceneProgressStore(dir).apply { use("a") }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        first.replaceFile = { source, target ->
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
        val writer = thread { first.update { it.copy(finishedScenes = setOf(SceneId("first"))) } }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            second.update { it.copy(finishedScenes = setOf(SceneId("second"))) }
            assertEquals(SceneProgressStore.SaveStatus.Unsaved, second.saveStatus.value)
            assertFalse(dir.resolve("a.json").exists())
        } finally {
            release.countDown()
            writer.join(10000)
        }
        assertFalse(writer.isAlive)
        val published = dir.resolve("a.json").readBytes()
        assertFalse(second.retrySave("a", second.currentEpoch()))
        assertEquals(SceneProgressStore.SaveStatus.Conflict, second.saveStatus.value)
        assertArrayEquals(published, dir.resolve("a.json").readBytes())
        assertEquals(setOf(SceneId("first")), SceneProgressStore(dir).apply { use("a") }.book.value.finishedScenes)
    }

    @Test fun `stale store refuses to overwrite newer account file`() {
        val dir = Files.createTempDirectory("scene-two-stores").toFile()
        val first = SceneProgressStore(dir).apply { use("a") }
        val stale = SceneProgressStore(dir).apply { use("a") }
        first.update { it.copy(finishedScenes = setOf(SceneId("first"))) }
        val bytes = dir.resolve("a.json").readBytes()
        stale.update { it.copy(finishedScenes = setOf(SceneId("second"))) }
        assertArrayEquals(bytes, dir.resolve("a.json").readBytes())
        assertEquals(SceneProgressStore.SaveStatus.Conflict, stale.saveStatus.value)
        assertEquals(setOf(SceneId("second")), stale.book.value.finishedScenes)
        FileChannel.open(dir.resolve("a.json.lock").toPath(), StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                assertFalse(stale.retrySave("a", stale.currentEpoch()))
                assertEquals(SceneProgressStore.SaveStatus.Conflict, stale.saveStatus.value)
            }
        }
        assertArrayEquals(bytes, dir.resolve("a.json").readBytes())
    }
}

/** A separate JVM holds the same advisory file lock until the test releases it. */
object SceneProgressLockProcess {
    @JvmStatic fun main(args: Array<String>) {
        FileChannel.open(Path.of(args.single()), StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                println("locked")
                System.out.flush()
                readlnOrNull()
            }
        }
    }
}
