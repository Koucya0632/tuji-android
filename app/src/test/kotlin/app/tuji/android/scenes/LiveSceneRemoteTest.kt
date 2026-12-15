package app.tuji.android.scenes

import app.tuji.android.core.network.ApiError
import app.tuji.android.core.network.TujiJson
import app.tuji.android.core.scenes.RemoteSceneIndex
import app.tuji.android.core.scenes.SceneId
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSceneRemoteTest {
    private val sha = "a".repeat(64)

    /** What `GET /api/scenes` sends (tuji-web lib/scenes/http.ts), with a field this app does not know. */
    private val wire = """
        {"filesBase":"https://cdn.example.com/storage/v1/object/public/scene-media/files",
         "updatedAt":"2026-12-15T00:00:00Z",
         "groups":[{"id":"money","title":{"zh-Hant":"錢","zh-Hans":"钱","en":"Money"},"scenes":["bank"]}],
         "scenes":[{"id":"bank","revision":2,"schemaVersion":3,"destination":"japan","package":"$sha.json","draft":true,"pushedBy":"x"}]}
    """

    private val published = RemoteSceneIndex("https://cdn.example.com/p", emptyList(), emptyList())
    private val draft = RemoteSceneIndex("https://cdn.example.com/d", emptyList(), emptyList())

    private var server: HttpServer? = null

    @After fun stop() {
        server?.stop(0)
    }

    @Test fun `the server's catalogue decodes, extra fields and all`() {
        val index = TujiJson.decodeFromString(RemoteSceneIndex.serializer(), wire)
        assertEquals(listOf(SceneId("bank")), index.groups.single().scenes)
        val bank = index.entry(SceneId("bank"))!!
        assertEquals("$sha.json", bank.packageFile)
        assertTrue(bank.draft)
        val empty = TujiJson.decodeFromString(RemoteSceneIndex.serializer(), """{"filesBase":"https://x","groups":[],"scenes":[]}""")
        assertTrue(empty.scenes.isEmpty())
    }

    @Test fun `a refused draft catalogue falls back to the published one`() = runTest {
        var asked = 0
        val remote = LiveSceneRemote(index = { asked++; published }, drafts = { throw ApiError.Http(403, null) })
        assertEquals(published, remote.index())
        assertEquals(1, asked)
        assertEquals(draft, LiveSceneRemote(index = { error("not asked") }, drafts = { draft }).index())
    }

    @Test fun `without drafts only the published catalogue is asked`() = runTest {
        assertEquals(published, LiveSceneRemote(index = { published }, drafts = null).index())
    }

    @Test fun `a file comes from the files base, and anything but 200 fails`() = runTest {
        val clip = "clip".toByteArray()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { server = it }
        http.createContext("/files/$sha.mp3") { exchange ->
            exchange.sendResponseHeaders(200, clip.size.toLong())
            exchange.responseBody.use { it.write(clip) }
        }
        http.createContext("/files/") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        http.start()
        val base = "http://127.0.0.1:${http.address.port}/files"
        val remote = LiveSceneRemote(index = { published }, drafts = null)
        assertArrayEquals(clip, remote.file("$sha.mp3", base))
        val missing = runCatching { remote.file("${"b".repeat(64)}.mp3", base) }.exceptionOrNull()
        assertTrue("got $missing", missing is IOException)
        val outside = runCatching { remote.file("../x.mp3", base) }.exceptionOrNull()
        assertTrue("got $outside", outside is IllegalArgumentException)
    }
}
