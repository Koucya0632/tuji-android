package app.tuji.android.core.scenes

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SceneStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private val root: File get() = File(temp.root, "scene-packages")
    private val store: SceneStore get() = SceneStore(root)

    private fun everything(): List<String> = root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).path }.toList()

    private fun bank(media: List<Pair<String, String>>) = SceneFixture.pkg(SceneFixture.sceneJson("bank", revision = 2), media)

    @Test fun `a whole file is kept under its name`() {
        val clip = "clip".toByteArray()
        val name = SceneFixture.file("clip", "mp3")
        store.saveFile(clip, name)
        store.saveFile(clip, name)
        assertEquals(setOf(name), store.files())
        assertEquals("clip", File(store.path(name)).readText())
        assertEquals(1, everything().size)
    }

    @Test fun `a file whose bytes do not match its name is refused and leaves nothing`() {
        val name = SceneFixture.file("clip", "mp3")
        assertFailsWith<SceneStore.Corrupt> { store.saveFile("cli".toByteArray(), name) }
        val (bytes, file) = bank(emptyList())
        assertFailsWith<SceneStore.Corrupt> { store.savePackage(bytes.copyOf(bytes.size - 1), file) }
        assertTrue(everything().isEmpty())
    }

    @Test fun `a write that fails leaves no half file`() {
        root.mkdirs()
        // Nothing can be written where the files go.
        File(root, "files").writeText("")
        assertFailsWith<Exception> { store.saveFile("clip".toByteArray(), SceneFixture.file("clip", "mp3")) }
        assertEquals(listOf("files"), everything())
    }

    @Test fun `a name that leaves the folder does not decode`() {
        assertFalse(SceneFileName.isValid("../x.mp3"))
        assertFalse(SceneFileName.isValid(SceneFixture.file("a", "exe")))
        assertTrue(SceneFileName.isValid(SceneFixture.file("a", "png")))
        assertFailsWith<Exception> {
            SceneCatalog.json.decodeFromString(SceneMediaFile.serializer(), """{"name":"a.mp3","file":"../x.mp3","bytes":1}""")
        }
        assertFailsWith<Exception> { store.saveFile("x".toByteArray(), "../x.mp3") }
    }

    @Test fun `the index survives a relaunch`() {
        assertNull(store.index())
        val bank = SceneFixture.stored(SceneFixture.sceneJson("bank"), listOf("bank.q0.p1.mp3" to "clip"))
        val index = SceneFixture.index(listOf(SceneFixture.entry(bank, draft = true)), listOf("money" to listOf("bank")))
        store.save(index)
        assertEquals(index, SceneStore(root).index())
    }

    @Test fun `an unreadable package is skipped and the rest still load`() {
        val (good, goodFile) = bank(listOf("bank.q0.p1.mp3" to "clip"))
        store.savePackage(good, goodFile)
        val newer = """{"packageVersion":2,"scene":{},"media":[]}"""
        store.savePackage(newer.toByteArray(), SceneFixture.file(newer, "json"))
        val logged = mutableListOf<String>()
        val packages = SceneStore(root) { logged += it }.packages()
        assertEquals(listOf(goodFile), packages.map { it.file })
        assertEquals("bank", packages.single().content.scene.id.raw)
        assertEquals(1, logged.size)
    }

    @Test fun `empty and multi-chunk cached files pass verification`() {
        val samples = listOf(ByteArray(0), ByteArray(131_073) { 42 })
        val names = samples.map { SceneStore.sha256(it) + ".mp3" }
        samples.zip(names).forEach { (bytes, name) -> store.saveFile(bytes, name) }
        assertEquals(names.toSet(), store.files())
    }

    @Test fun `changed cached files are rejected and valid replacements recover`() {
        val clip = "clip".toByteArray()
        val clipName = SceneFixture.file("clip", "mp3")
        val (packageBytes, packageName) = bank(emptyList())
        store.saveFile(clip, clipName)
        store.savePackage(packageBytes, packageName)
        assertTrue(clipName in store.files())
        assertEquals(listOf(packageName), store.packages().map { it.file })
        File(store.path(clipName)).writeText("damaged")
        // Whitespace keeps the JSON decodable while changing its content hash.
        File(root, "packages/$packageName").writeBytes(packageBytes + byteArrayOf(32))
        assertFalse(clipName in store.files())
        assertTrue(store.packages().isEmpty())
        store.saveFile(clip, clipName)
        store.savePackage(packageBytes, packageName)
        assertTrue(clipName in store.files())
        assertEquals(listOf(packageName), store.packages().map { it.file })
    }

    @Test fun `pruning keeps what the kept packages name`() {
        val shared = SceneFixture.file("shared", "mp3")
        val (first, firstFile) = bank(listOf("bank.q0.p1.mp3" to "shared", "bg-bank" to "photo"))
        val secondScene = SceneFixture.sceneJson("post", revision = 2)
        val (second, secondFile) = SceneFixture.pkg(secondScene, listOf("post.q0.p1.mp3" to "shared", "bg-post" to "other"))
        listOf(first to firstFile, second to secondFile).forEach { (bytes, file) -> store.savePackage(bytes, file) }
        listOf("shared" to "mp3", "photo" to "jpg", "other" to "jpg").forEach { (c, ext) ->
            store.saveFile(c.toByteArray(), SceneFixture.file(c, ext))
        }
        store.prune(keeping = setOf(firstFile))
        assertEquals(listOf(firstFile), store.packages().map { it.file })
        assertEquals(setOf(shared, SceneFixture.file("photo", "jpg")), store.files())
    }

    private inline fun <reified T : Throwable> assertFailsWith(block: () -> Unit) {
        val thrown = runCatching(block).exceptionOrNull()
        assertTrue("expected ${T::class.simpleName}, got $thrown", thrown is T)
    }
}
